package com.doctrace.rag.assistant.service;

import com.doctrace.rag.assistant.generation.GenerationContext;
import com.doctrace.rag.assistant.model.entity.AssistantMessageEntity;
import com.doctrace.rag.assistant.mapper.AssistantSessionMapper;
import java.util.UUID;
import com.doctrace.rag.assistant.agent.AssistantCheckpointStore;
import com.doctrace.rag.assistant.mapper.AssistantMessageMapper;
import com.doctrace.rag.assistant.model.dto.chat.AssistantChatRequest;
import com.doctrace.rag.assistant.model.dto.chat.AssistantResumeRequest;
import com.doctrace.rag.assistant.model.dto.message.AssistantMessageCreateDTO;
import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.doctrace.rag.assistant.model.vo.chat.AssistantChatResponse;
import com.doctrace.rag.assistant.model.vo.chat.AssistantChatStreamEvent;
import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;
import com.doctrace.rag.auth.CurrentUserService;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.group.service.GroupMembershipService;
import com.doctrace.rag.metrics.LlmEndpoint;
import com.doctrace.rag.metrics.LlmModule;
import com.doctrace.rag.metrics.collector.LlmUsageCollector;
import com.doctrace.rag.metrics.cost.LlmCostCalculator;
import com.doctrace.rag.metrics.model.dto.LlmUsageRecordDTO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * 助手核心服务。
 * <p>编排聊天流程，包括消息验证、用户消息持久化、Agent 调用、助手回复持久化等。</p>
 * <p>提供同步聊天和流式聊天两种模式，两种模式共享相同的业务流程编排。</p>
 */
@Service
public class AssistantService {

    private final AssistantMessageMapper messages;
    private final AssistantConversationService assistantConversationService;
    private final AssistantSessionMapper sessions;
    private final GroupMembershipService groupMembershipService;
    private final CurrentUserService currentUserService;
    private final ObjectMapper objectMapper;
    private final LlmUsageCollector llmUsageCollector;
    private final LlmCostCalculator llmCostCalculator;

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);
    // 统计使用当前对话模型，避免切换供应商后仍按固定模型计算费用。
    @org.springframework.beans.factory.annotation.Value("${doctrace.chat-model:${spring.ai.openai.chat.options.model:${spring.ai.dashscope.chat.options.model:qwen-plus}}}")
    private String modelName = "qwen-plus";
    private static final int TOKEN_ESTIMATE_DIVISOR = 4;

    public AssistantService(
            AssistantMessageMapper messages,
            AssistantConversationService assistantConversationService,
            AssistantSessionMapper sessions,
            GroupMembershipService groupMembershipService,
            CurrentUserService currentUserService,
            ObjectMapper objectMapper,
            LlmUsageCollector llmUsageCollector,
            LlmCostCalculator llmCostCalculator
    ) {
        this.messages = messages;
        this.assistantConversationService = assistantConversationService;
        this.sessions = sessions;
        this.groupMembershipService = groupMembershipService;
        this.currentUserService = currentUserService;
        this.objectMapper = objectMapper;
        this.llmUsageCollector = llmUsageCollector;
        this.llmCostCalculator = llmCostCalculator;
    }

    @Transactional
    public GenerationContext prepare(AssistantChatRequest input) {
        var request = requireChatRequest(input);
        Long user = currentUserService.requireBusinessUser().userId();
        lockSession(user, request.sessionId());
        if (messages.selectPending(request.sessionId()) != null) {
            throw new BusinessException("请先回答或取消当前会话的待确认问题");
        }
        requireKnowledgeBaseReadableIfNeeded(request);
        return create(user, request, null, null);
    }

    @Transactional
    public GenerationContext resume(AssistantResumeRequest input) {
        Long user = currentUserService.requireBusinessUser().userId();
        lockSession(user, input.sessionId());
        var row = messages.selectPending(input.sessionId());
        if (row == null) {
            throw new BusinessException("问题已处理或已失效，请刷新会话");
        }
        AssistantClarification pending;
        try {
            pending = objectMapper.readValue(row.getStructuredPayload(), AssistantClarification.class);
        } catch (JsonProcessingException ex) {
            throw new BusinessException("无法读取待确认问题", ex);
        }
        if (!input.runId().equals(pending.runId())) {
            throw new BusinessException("确认请求与当前问题不匹配");
        }
        var resolved = pending.resolve(input.answerFor(pending));
        // 只信任数据库中原轮次的模式与联网授权，恢复请求不能更改检索范围。
        var mode = AssistantToolMode.valueOf(row.getToolMode());
        if (resolved.status() == AssistantClarification.Status.ANSWERED && mode == AssistantToolMode.KB_SEARCH) {
            groupMembershipService.requireGroupReadable(row.getGroupId());
        }
        // 恢复执行时先保留待确认状态；只有成功或主动停止才消费快照。
        boolean cancelled = resolved.status() == AssistantClarification.Status.CANCELLED;
        if (cancelled) {
            consume(user, input.sessionId(), row.getId(), resolved);
            return new GenerationContext(user, null, null, null, row.getId(), resolved, row.getId());
        }
        var request = new AssistantChatRequest(input.sessionId(), resolved.answer(),
                mode, row.getGroupId(), null, mode == AssistantToolMode.CHAT && resolved.webSearchEnabled());
        return create(user, request, resolved, row.getId());
    }

    private void consume(Long user, Long session, Long cardId, AssistantClarification card) {
        if (messages.resolvePending(cardId, serialize(card)) != 1) throw new BusinessException("问题已处理");
        messages.deleteCheckpointThread(AssistantCheckpointStore.thread(user, session, card.runId()));
    }

    private void lockSession(Long userId, Long sessionId) {
        if (messages.lockSession(sessionId, userId) == null) {
            throw new BusinessException("会话不存在");
        }
        if (messages.generating(sessionId)) throw new BusinessException("当前会话正在生成");
    }

    private String serialize(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            throw new BusinessException("保存消息附加信息失败", ex);
        }
    }

    private GenerationContext create(Long user, AssistantChatRequest request, AssistantClarification card, Long cardId) {
        Long questionId;
        if (request.retryMessageId() == null) {
            questionId = assistantConversationService.saveUserMessage(user, new AssistantMessageCreateDTO(
                    request.sessionId(), request.toolMode(), request.groupId(), request.message(), null)).messageId();
        } else {
            var source = messages.retrySource(request.sessionId(), request.retryMessageId());
            if (source == null || !source.getContent().equals(request.message().strip())
                    || !source.getToolMode().equals(request.toolMode().name())
                    || !java.util.Objects.equals(source.getGroupId(), request.groupId())) {
                throw new BusinessException("请刷新后重试最新回答");
            }
            questionId = source.getId();
        }
        var row = new AssistantMessageEntity();
        row.setSessionId(request.sessionId());
        row.setRunId(UUID.randomUUID().toString());
        row.setRole("ASSISTANT");
        row.setStatus("GENERATING");
        row.setParentMessageId(questionId);
        row.setToolMode(request.toolMode().name());
        row.setGroupId(request.groupId());
        row.setContent("");
        row.setCreatedAt(java.time.LocalDateTime.now());
        if (messages.insert(row) != 1 || row.getId() == null) throw new BusinessException("初始化回答失败");
        return new GenerationContext(user, request, row.getRunId(), questionId, row.getId(), card, cardId);
    }

    // 保存最终结果与消费确认卡片必须原子提交，失败时仍可从原快照恢复。
    @Transactional
    public void finish(GenerationContext ctx, String status, String content, String error, Object next) {
        var session = ctx.request().sessionId();
        if (messages.lockSession(session, ctx.user()) == null ||
                messages.writeRun(ctx.runId(), content, status, error, next == null ? null : serialize(next)) != 1) {
            throw new BusinessException("生成状态已变化，请刷新会话");
        }
        if (ctx.confirmation() != null && ("COMPLETED".equals(status) || "STOPPED".equals(status))) {
            consume(ctx.user(), session, ctx.cardId(), ctx.confirmation());
        }
        sessions.updateLastMessageAt(session, ctx.user(), java.time.LocalDateTime.now());
    }

    public Long userId() { return currentUserService.requireBusinessUser().userId(); }

    public void authorize(Long user, Long session, Long group) {
        if (!currentUserService.requireBusinessUser().userId().equals(user)
                || sessions.selectByIdAndUserId(session, user) == null) throw new BusinessException("会话不存在");
        if (group != null) groupMembershipService.requireGroupReadable(group);
    }

    /**
     * 校验聊天请求参数的合法性。
     * <p>检查请求是否为 {@code null}，并根据工具模式校验 {@code groupId} 的传递规则：
     * {@code CHAT} 模式不允许传 {@code groupId}，{@code KB_SEARCH} 模式必须传 {@code groupId}。</p>
     *
     * @param chatRequest 聊天请求体
     * @return 校验通过后的聊天请求体
     * @throws BusinessException 如果参数校验失败
     */
    private AssistantChatRequest requireChatRequest(AssistantChatRequest chatRequest) {
        if (chatRequest == null) {
            throw new BusinessException("聊天请求不能为空");
        }
        if (chatRequest.webSearchEnabled() && chatRequest.toolMode() != AssistantToolMode.CHAT) {
            throw new BusinessException("知识库模式不支持联网搜索");
        }
        if (chatRequest.toolMode() == AssistantToolMode.CHAT && chatRequest.groupId() != null) {
            throw new BusinessException("CHAT 模式不允许传 groupId");
        }
        if (chatRequest.toolMode() == AssistantToolMode.KB_SEARCH && chatRequest.groupId() == null) {
            throw new BusinessException("KB_SEARCH 模式必须传 groupId");
        }
        return chatRequest;
    }

    /**
     * 按需校验知识库可读权限。
     * <p>当工具模式为 {@code KB_SEARCH} 时，校验当前用户对目标知识库组的可读权限。</p>
     *
     * @param safeRequest 已校验的聊天请求体
     */
    private void requireKnowledgeBaseReadableIfNeeded(AssistantChatRequest safeRequest) {
        if (safeRequest.toolMode() == AssistantToolMode.KB_SEARCH) {
            groupMembershipService.requireGroupReadable(safeRequest.groupId());
        }
    }

    /**
     * Token 估算：基于字符数除以 4 的简化估算。
     * <p>ReactAgent 框架不直接暴露 token usage，因此采用估算方式。
     * 未来若框架支持精确 token 返回，可替换为精确值。</p>
     */
    private int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return text.length() / TOKEN_ESTIMATE_DIVISOR;
    }

    /**
     * 记录 LLM 用量。
     * <p>统计记录通过 try-catch 保护，确保不影响主业务流程。</p>
     */
    public void recordUsage(
            Long userId,
            Long groupId,
            Long sessionId,
            String endpoint,
            String userMessage,
            String reply,
            long startTime,
            boolean success,
            String errorMessage
    ) {
        try {
            long latencyMs = System.currentTimeMillis() - startTime;
            int promptTokens = estimateTokens(userMessage);
            int completionTokens = estimateTokens(reply);
            int totalTokens = promptTokens + completionTokens;

            BigDecimal costAmount = llmCostCalculator.calculate(modelName, promptTokens, completionTokens);

            LlmUsageRecordDTO record = LlmUsageRecordDTO.builder()
                    .userId(userId)
                    .groupId(groupId)
                    .module(LlmModule.ASSISTANT)
                    .endpoint(endpoint)
                    .sessionId(sessionId != null ? sessionId.toString() : null)
                    .promptTokens(promptTokens)
                    .completionTokens(completionTokens)
                    .totalTokens(totalTokens)
                    .isEstimated(true)
                    .costAmount(costAmount)
                    .latencyMs(latencyMs)
                    .success(success)
                    .errorMessage(errorMessage)
                    .modelName(modelName)
                    .build();

            llmUsageCollector.record(record);

            if (log.isDebugEnabled()) {
                log.debug("Assistant LLM 用量已记录: endpoint={}, success={}, promptTokens={}, completionTokens={}, totalTokens={}, latencyMs={}",
                        endpoint, success, promptTokens, completionTokens, totalTokens, latencyMs);
            }
        } catch (Exception e) {
            log.warn("Assistant LLM 用量记录失败，不影响主流程: {}", e.getMessage(), e);
        }
    }
}
