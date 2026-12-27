package com.doctrace.rag.assistant.agent;

import com.alibaba.cloud.ai.graph.CompileConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelCallHandler;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelInterceptor;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelRequest;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelResponse;
import org.springframework.ai.chat.messages.AssistantMessage;
import com.alibaba.cloud.ai.graph.agent.hook.hip.HumanInTheLoopHook;
import com.alibaba.cloud.ai.graph.checkpoint.config.SaverConfig;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.doctrace.rag.assistant.memory.AssistantContextManager;
import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import com.doctrace.rag.engine.web.WebTools;

/**
 * 助手 React Agent 工厂。
 * <p>负责创建配置好的 {@link ReactAgent} 实例，根据不同的工具模式（CHAT/KB_SEARCH）
 * 动态添加知识库检索工具和方法工具上下文。</p>
 */
@Component
public class AssistantReactAgentFactory {

    // 澄清后还要经历“askUser 返回反馈 → 模型决定检索 → 检索 → 模型回答”。
    // 递归上限过小会导致图在最终回答前被截断，返回空 AssistantMessage。
    private static final int AGENT_RECURSION_LIMIT = 60;
    private static final String INVALID_ARGUMENTS_REPLY = "本轮工具参数有误，未能完成请求，请重试。";
    private static final String ANSWER_ONLY = "__answer_only__";

    private final ChatModel chatModel;
    private final AssistantContextManager contexts;
    private final AssistantKnowledgeBaseTool assistantKnowledgeBaseTool;

    public AssistantReactAgentFactory(
            ChatModel chatModel,
            AssistantContextManager contexts,
            AssistantKnowledgeBaseTool assistantKnowledgeBaseTool
    ) {
        this.chatModel = chatModel;
        this.contexts = contexts;
        this.assistantKnowledgeBaseTool = assistantKnowledgeBaseTool;
    }

    /**
     * 创建配置好的 ReactAgent 实例。
     * <p>根据指定的 instruction、工具模式和知识库组 ID 构建 Agent，
     * 两种模式均可提问，网页工具与知识库工具互斥。</p>
     * <p>Agent 配置了运行级上下文管理、检查点保存器和递归上限，
     * 确保单次调用能完成"模型推理 → 工具执行 → 最终回复"的完整链路。</p>
     *
     * @param instruction  系统提示词，设定 Agent 的角色和行为规范
     * @param toolMode     工具模式（CHAT 仅对话 / KB_SEARCH 知识库检索）
     * @param groupId      知识库组 ID，仅 KB_SEARCH 模式生效，CHAT 模式可传 {@code null}
     * @param resultHolder 知识库检索结果持有器，用于跨步骤传递检索引用
     * @param saver 本次运行的图状态缓存
     * @param confirmed 仅恢复请求提供的已确认澄清
     * @return 构建完成的 ReactAgent 实例
     */
    public ReactAgent createAgent(
            Long userId, Long sessionId, String instruction,
            AssistantToolMode toolMode,
            Long groupId,
            AssistantKnowledgeBaseToolResultHolder resultHolder,
            MemorySaver saver,
            AssistantClarification confirmed, WebTools web, AssistantScheduleTool schedules, boolean scheduled,
            AssistantReplyGuard guard
    ) {
        var model = scheduled ? contexts.forSchedule(chatModel, sessionId)
                : contexts.forRun(chatModel, userId, sessionId, web != null);
        com.alibaba.cloud.ai.graph.agent.Builder builder = ReactAgent.builder()
                .name("assistant_chat_agent")
                .model(model)
                .instruction(instruction)
                .compileConfig(CompileConfig.builder()
                        .saverConfig(SaverConfig.builder().register(saver).build())
                        .recursionLimit(AGENT_RECURSION_LIMIT)
                        .build());
        var review = HumanInTheLoopHook.builder().approvalOn(AskUserTool.NAME, "请补充信息").build();
        var tools = new ArrayList<Object>();
        if (!scheduled) tools.add(new AskUserTool(confirmed == null ? null : confirmed.answer()));
        if (schedules != null) tools.add(schedules);
        boolean kb = toolMode == AssistantToolMode.KB_SEARCH;
        if (kb) {
            tools.add(assistantKnowledgeBaseTool.forRun(chatModel));
            builder.toolContext(Map.of(
                    AssistantKnowledgeBaseTool.GROUP_ID_CONTEXT_KEY, groupId,
                    AssistantKnowledgeBaseTool.RESULT_HOLDER_CONTEXT_KEY, resultHolder));
        } else if (web != null) {
            tools.add(web);
        }
        var callbacks = ToolCallbacks.from(tools.toArray());
        var arguments = new AssistantToolArguments(callbacks, confirmed == null ? null : confirmed.callId());
        if (!scheduled) builder.hooks(arguments.new BeforeClarification(), review);
        if (callbacks.length > 0) builder.tools(callbacks);
        builder.interceptors(arguments, new ModelInterceptor() {
                    private boolean finalAnswerRequested;

                    @Override
                    public String getName() { return "limit_round_tools"; }

                    @Override
                    public ModelResponse interceptModel(ModelRequest request, ModelCallHandler next) {
                        if (schedules != null && schedules.pending() != null)
                            return ModelResponse.of(new AssistantMessage("请确认定时任务"));
                        String message = resultHolder.terminalMessage();
                        if (message != null) return ModelResponse.of(new AssistantMessage(message));
                        guard.remember(model, request);
                        boolean exhausted = web != null && web.started() && !web.canSearch();
                        if (exhausted || AssistantToolArguments.correctionExhausted(request.getMessages())) {
                            boolean hasEvidence = resultHolder.hasEvidence() || (web != null && web.hasSources());
                            if ((!exhausted && !hasEvidence) || finalAnswerRequested) {
                                return ModelResponse.of(new AssistantMessage(INVALID_ARGUMENTS_REPLY));
                            }
                            finalAnswerRequested = true;
                            return next.call(ModelRequest.builder(request)
                                    .systemMessage(AssistantReplyGuard.answerOnly(request.getSystemMessage()))
                                    .tools(List.of(ANSWER_ONLY)).build());
                        }
                        // 成功后只让模型整理知识库证据。网页检索开始后不再接受澄清，避免正文进入快照。
                        var allowed = new ArrayList<String>();
                        if (!scheduled && !resultHolder.started() && (web == null || !web.started())) {
                            if (confirmed == null) allowed.add(AskUserTool.NAME);
                            if (schedules != null) allowed.addAll(AssistantScheduleTool.NAMES);
                        }
                        if (kb && !resultHolder.started()) allowed.add(AssistantKnowledgeBaseTool.TOOL_NAME);
                        if (!kb && web != null) {
                            if (web.canSearch()) allowed.add("webSearch");
                            if (web.canFetch()) allowed.add("webFetch");
                        }
                        // Alibaba 1.1.2 的空集合表示不过滤，用不匹配的名称筛掉全部回调。
                        if (allowed.isEmpty()) allowed.add(ANSWER_ONLY);
                        return next.call(ModelRequest.builder(request).tools(allowed).build());
                    }
                });
        return builder.build();
    }
}
