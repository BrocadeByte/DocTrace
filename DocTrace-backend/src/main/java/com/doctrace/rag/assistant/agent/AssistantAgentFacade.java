package com.doctrace.rag.assistant.agent;

import com.alibaba.cloud.ai.graph.NodeOutput;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.doctrace.rag.engine.web.WebSearchService;
import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.alibaba.cloud.ai.graph.action.InterruptionMetadata.ToolFeedback;
import com.alibaba.cloud.ai.graph.action.InterruptionMetadata;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.alibaba.cloud.ai.graph.streaming.OutputType;
import com.alibaba.cloud.ai.graph.streaming.StreamingOutput;
import com.doctrace.rag.assistant.model.dto.chat.AssistantChatRequest;
import com.doctrace.rag.assistant.model.vo.chat.AssistantAgentResult;
import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;
import com.doctrace.rag.assistant.support.config.AssistantPromptContextBuilder;
import com.doctrace.rag.assistant.support.config.AssistantRunnableConfigFactory;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.common.exception.ForbiddenException;
import com.doctrace.rag.common.exception.UnauthorizedException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.stereotype.Component;
import com.doctrace.rag.schedule.ScheduleService;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 助手 Agent 门面服务。
 * <p>封装 ReactAgent 的调用逻辑，提供同步聊天和流式聊天的统一入口。</p>
 * <p>负责构建运行时 instruction 和 RunnableConfig，处理 Agent 调用结果，
 * 并在调用失败时转换为业务异常抛出。</p>
 */
@Component
public class AssistantAgentFacade {
    private static final Logger log = LoggerFactory.getLogger(AssistantAgentFacade.class);

    private final ScheduleService schedules;
    private final AssistantCheckpointStore checkpoints;
    private final WebSearchService webSearch;
    private final ObjectMapper json;
    private final AssistantReactAgentFactory assistantReactAgentFactory;
    private final AssistantRunnableConfigFactory assistantRunnableConfigFactory;
    private final AssistantPromptContextBuilder assistantPromptContextBuilder;

    public AssistantAgentFacade(AssistantReactAgentFactory factory, AssistantRunnableConfigFactory configs,
                                AssistantPromptContextBuilder prompts, AssistantCheckpointStore checkpoints,
                                ObjectMapper json, WebSearchService webSearch) {
        this(factory, configs, prompts, checkpoints, json, webSearch, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AssistantAgentFacade(
            AssistantReactAgentFactory assistantReactAgentFactory,
            AssistantRunnableConfigFactory assistantRunnableConfigFactory,
            AssistantPromptContextBuilder assistantPromptContextBuilder,
            AssistantCheckpointStore checkpoints,
            ObjectMapper json, WebSearchService webSearch, ScheduleService schedules
    ) {
        this.schedules = schedules;
        this.checkpoints = checkpoints;
        this.json = json;
        this.webSearch = webSearch;
        this.assistantReactAgentFactory = assistantReactAgentFactory;
        this.assistantRunnableConfigFactory = assistantRunnableConfigFactory;
        this.assistantPromptContextBuilder = assistantPromptContextBuilder;
    }

    /** 首次请求传原问题，恢复时只提交确认反馈，避免重复执行首轮推理。 */
    public AssistantAgentResult execute(Long userId, AssistantChatRequest request,
                                        AssistantClarification confirmed, Consumer<String> delta) {
        return execute(userId, request, confirmed, delta, reactor.core.publisher.Mono.never(), ignored -> {}, false);
    }

    public AssistantAgentResult execute(Long userId, AssistantChatRequest request,
                                        AssistantClarification confirmed, Consumer<String> delta,
                                        reactor.core.publisher.Mono<Boolean> cancel, Consumer<String> progress) {
        return execute(userId, request, confirmed, delta, cancel, progress, false);
    }

    public AssistantAgentResult execute(Long userId, AssistantChatRequest request,
                                        AssistantClarification confirmed, Consumer<String> delta,
                                        reactor.core.publisher.Mono<Boolean> cancel, Consumer<String> progress,
                                        boolean scheduled) {
        Long session = request.sessionId();
        var mode = request.toolMode();
        Long group = request.groupId();
        UUID run = confirmed == null ? UUID.randomUUID() : confirmed.runId();
        var config = assistantRunnableConfigFactory.create(userId, session, mode, group, run);
        var saver = new MemorySaver();
        var holder = new AssistantKnowledgeBaseToolResultHolder();
        var sources = new AssistantEvidence(delta);
        var guard = new AssistantReplyGuard(mode == AssistantToolMode.KB_SEARCH ? sources : delta);
        var web = request.webSearchEnabled() && mode == AssistantToolMode.CHAT
                ? webSearch.newRound(confirmed == null ? request.message() : confirmed.originalQuestion() + " " + confirmed.answer(), progress)
                : null;
        String instruction = assistantPromptContextBuilder.buildChatInstruction(session, mode, web != null);
        var tools = scheduled || schedules == null ? null : new AssistantScheduleTool(schedules, userId, group);
        if (scheduled || tools != null) instruction += AssistantScheduleTool.instruction(scheduled);
        ReactAgent agent = assistantReactAgentFactory.createAgent(userId, session, instruction, mode, group, holder, saver,
                confirmed, web, tools, scheduled, guard);
        try {
            if (confirmed != null) {
                config = restore(config, saver, confirmed);
            }
            StringBuilder reply = new StringBuilder();
            NodeOutput output;
            if (delta == null) {
                output = (confirmed == null ? agent.invokeAndGetOutput(request.message(), config)
                        : agent.invokeAndGetOutput(Map.of(), config)).orElseThrow();
            } else {
                var stream = confirmed == null ? agent.stream(request.message(), config) : agent.stream(Map.of(), config);
                output = stream.takeUntilOther(cancel).doOnNext(item -> handleStreamingOutput(item, guard, reply)).blockLast();
            }
            // 工具层已截断模型循环，鉴权异常仍需交给上层处理，不能伪装成空结果。
            if (holder.failure() instanceof ForbiddenException forbidden) throw forbidden;
            if (holder.failure() instanceof UnauthorizedException unauthorized) throw unauthorized;
            if (tools != null && tools.pending() != null) {
                var card = tools.card(run, request.message());
                return new AssistantAgentResult(card.prompt().question(), List.of(), card, List.of());
            }
            if (scheduled && mode == AssistantToolMode.KB_SEARCH && !holder.started())
                throw new BusinessException("未完成指定知识库检索，请调整任务指令");
            if (scheduled && holder.failure() != null) throw new BusinessException("知识库检索失败");
            if (scheduled && web != null && web.started() && !web.hasSources())
                throw new BusinessException("联网检索未取得可核实的资料");
            if (holder.terminalMessage() != null) {
                return new AssistantAgentResult(holder.terminalMessage(), List.of());
            }
            if (output instanceof InterruptionMetadata pause) {
                if (scheduled || confirmed != null || holder.started() || (web != null && web.started())) {
                    throw new BusinessException("本轮已经确认或已检索，请补充信息后重试");
                }
                return interrupt(pause, run, request.message(), config, saver, web != null);
            }
            if (reply.isEmpty() && output != null) {
                List<Message> messages = output.state().<List<Message>>value("messages").orElse(List.of());
                if (!messages.isEmpty() && messages.getLast() instanceof AssistantMessage last
                        && !last.hasToolCalls() && last.getText() != null) {
                    reply.append(last.getText());
                }
            }
            if (guard.leaked(reply)) {
                log.warn("助手正文包含工具协议，禁用工具重新生成一次 sessionId={}, runId={}, scheduled={}", session, run, scheduled);
                String recovered = guard.retry(delta != null, cancel);
                reply.setLength(0);
                reply.append(recovered);
            } else {
                guard.flush();
            }
            if (web != null && web.started() && (reply.toString().isBlank() || reply.toString().stripLeading().startsWith("[工具观察]"))) {
                return AssistantAgentResult.withoutCitations("未能根据网页资料生成可靠回答，请缩小范围或更换网址。");
            }
            if (reply.toString().isBlank()) {
                throw new BusinessException("助手返回内容为空");
            }
            if (mode == AssistantToolMode.KB_SEARCH) {
                var verified = sources.resolve(reply.toString(), holder.evidences());
                if (verified.text().isBlank()) throw new BusinessException("助手返回内容为空");
                return new AssistantAgentResult(holder.notice() + verified.text(), verified.citations());
            }
            String text = reply.toString().strip();
            return new AssistantAgentResult(text, List.of(), null,
                    web == null ? List.of() : web.citations(text));
        } catch (BusinessException | ForbiddenException | UnauthorizedException ex) {
            throw ex;
        } catch (Exception ex) {
            log.error("助手调用失败 sessionId={}, runId={}", session, run, ex);
            throw new BusinessException("助手调用失败，请重试", ex);
        }
    }

    private RunnableConfig restore(RunnableConfig config, MemorySaver saver, AssistantClarification confirmed)
            throws Exception {
        saver.put(config, checkpoints.load(config));
        // addHumanFeedback 自身触发恢复，额外调用 resume() 会覆盖反馈。
        var feedback = InterruptionMetadata.builder()
                .addToolFeedback(ToolFeedback.builder().id(confirmed.callId()).name(AskUserTool.NAME)
                        .result(ToolFeedback.FeedbackResult.APPROVED).build())
                .build();
        return RunnableConfig.builder(config).addHumanFeedback(feedback).build();
    }

    private AssistantAgentResult interrupt(InterruptionMetadata pause, UUID run, String original,
                                           RunnableConfig config, MemorySaver saver, boolean webEnabled) throws java.io.IOException {
        // 混合批次中的检索参数是在用户回答前生成的，不能在恢复时自动批准。
        if (pause.toolFeedbacks().size() != 1 || !pause.getToolsAutomaticallyApproved().isEmpty()) {
            throw new BusinessException("本轮澄清请求重复或包含其他工具，请补充信息后重试");
        }
        var call = pause.toolFeedbacks().getFirst();
        if (!AskUserTool.NAME.equals(call.getName()) || call.getId() == null || call.getId().isBlank()) {
            throw new BusinessException("无法识别的确认请求");
        }
        var question = json.readerFor(AssistantClarification.Question.class)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .<AssistantClarification.Question>readValue(call.getArguments());
        var card = new AssistantClarification(run, call.getId(), original, question,
                AssistantClarification.Status.WAITING_CONFIRMATION, null, webEnabled);
        checkpoints.save(config, saver.get(config).orElseThrow());
        return new AssistantAgentResult(question.question(), List.of(), card, List.of());
    }

    private void handleStreamingOutput(
            NodeOutput output,
            Consumer<String> deltaConsumer,
            StringBuilder finalReply
    ) {
        if (!(output instanceof StreamingOutput streamingOutput)) {
            return;
        }
        OutputType type = streamingOutput.getOutputType();
        Message message = streamingOutput.message();
        if (!(message instanceof AssistantMessage assistantMessage)) {
            return;
        }
        if (type == OutputType.AGENT_MODEL_STREAMING) {
            // 正常流式路径下，模型边生成边向前端透传文本。
            String delta = normalizeStreamingDelta(assistantMessage.getText(), finalReply.toString());
            if (delta.isEmpty()) {
                return;
            }
            finalReply.append(delta);
            deltaConsumer.accept(delta);
            return;
        }
        // 工具调用前的过渡语不属于最终回答，完成帧与历史记录都使用最后一轮正文。
        if (type == OutputType.AGENT_MODEL_FINISHED && assistantMessage.hasToolCalls()) {
            finalReply.setLength(0);
            return;
        }
        if (type == OutputType.AGENT_MODEL_FINISHED
                && finalReply.isEmpty()) {
            // 某些情况下模型不会走 streaming delta，而是一次性在 finished 节点返回完整文本，这里兜底补发。
            String fullText = assistantMessage.getText();
            if (fullText == null || fullText.isBlank()) {
                return;
            }
            finalReply.append(fullText);
            deltaConsumer.accept(fullText);
        }
    }

    static String normalizeStreamingDelta(String candidateText, String accumulatedReply) {
        if (candidateText == null || candidateText.isEmpty()) {
            return "";
        }
        if (accumulatedReply.isEmpty()) {
            return candidateText;
        }
        // Spring AI Alibaba 的流式节点在某些模型下会反复返回“截至当前的全文”，
        // 这里需要把累计前缀裁掉，转换成真正的增量 delta，再交给前端做 append。
        if (candidateText.startsWith(accumulatedReply)) {
            return candidateText.substring(accumulatedReply.length());
        }
        return candidateText;
    }
}
