package com.doctrace.rag.assistant.agent;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.hook.HookPosition;
import com.alibaba.cloud.ai.graph.agent.hook.HookPositions;
import com.alibaba.cloud.ai.graph.agent.hook.JumpTo;
import com.alibaba.cloud.ai.graph.agent.hook.ModelHook;
import com.alibaba.cloud.ai.graph.agent.interceptor.ToolCallHandler;
import com.alibaba.cloud.ai.graph.agent.interceptor.ToolCallRequest;
import com.alibaba.cloud.ai.graph.agent.interceptor.ToolCallResponse;
import com.alibaba.cloud.ai.graph.agent.interceptor.ToolInterceptor;
import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;
import com.doctrace.rag.engine.web.WebTools;
import com.doctrace.rag.engine.web.WebUrlValidator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.tool.ToolCallback;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/** 校验送入工具的模型参数。每个 Agent 使用自身注册的工具定义。 */
public final class AssistantToolArguments extends ToolInterceptor {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                    DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    private static final JsonSchemaFactory SCHEMAS = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
    private static final String INVALID_ARGS = "INVALID_ARGS";
    private static final String INVALID_RESULT_PREFIX = "{\"code\":\"" + INVALID_ARGS + "\",";
    private final Map<String, JsonSchema> schemas;
    private String approvedCallId;

    AssistantToolArguments(ToolCallback[] callbacks, String approvedCallId) {
        this.schemas = Arrays.stream(callbacks).map(ToolCallback::getToolDefinition)
                .collect(Collectors.toUnmodifiableMap(definition -> definition.name(),
                        definition -> SCHEMAS.getSchema(definition.inputSchema())));
        this.approvedCallId = approvedCallId;
    }

    @Override
    public String getName() {
        return "validate_tool_arguments";
    }

    @Override
    public ToolCallResponse interceptToolCall(ToolCallRequest request, ToolCallHandler next) {
        String name = request.getToolName();
        String id = request.getToolCallId();
        List<Message> history = request.getExecutionContext()
                .map(context -> context.state().<List<Message>>value("messages").orElse(List.of()))
                .orElse(List.of());
        if (correctionExhausted(history)) {
            return result(id, name, "TOOLS_CLOSED", "本轮工具调用已结束。");
        }
        if (AskUserTool.NAME.equals(name) && approvedCallId != null && approvedCallId.equals(id)) {
            // 已展示的澄清卡片按原规则校验过，允许升级前的检查点恢复。
            approvedCallId = null;
            return next.call(request);
        }
        String error = validate(name, request.getArguments());
        if (error != null) {
            return result(id, name, INVALID_ARGS, error);
        }
        if (!AskUserTool.NAME.equals(name) && hasInvalidClarification(history)) {
            return result(id, name, "TOOL_SKIPPED", "同一批次的澄清参数有误，修正前暂不执行其他工具。");
        }
        return next.call(request);
    }

    private String validate(String name, String arguments) {
        JsonSchema schema = schemas.get(name);
        if (schema == null) return "当前助手未注册此工具。";
        ObjectNode input = readObject(arguments);
        if (input == null) return "参数必须是合法的 JSON 对象。";
        if (AssistantKnowledgeBaseTool.TOOL_NAME.equals(name)) {
            // 兼容模型附带 groupId 的旧行为，实际知识库始终由服务端 ToolContext 决定。
            input.remove(AssistantKnowledgeBaseTool.GROUP_ID_CONTEXT_KEY);
        }
        var error = schema.validate(input).stream().map(ValidationMessage::getMessage).sorted().findFirst();
        if (error.isPresent()) return error.get();
        return switch (name) {
            case AssistantKnowledgeBaseTool.TOOL_NAME -> input.path("query").textValue().isBlank()
                    ? "query 必须是非空字符串。" : null;
            case "webSearch" -> StreamSupport.stream(input.path("queries").spliterator(), false)
                    .map(item -> item.textValue().strip()).noneMatch(WebTools::isValidQuery)
                    ? "queries 必须包含至少一个非空且不超过 " + WebTools.MAX_QUERY_LENGTH + " 字的查询词。" : null;
            case "webFetch" -> WebUrlValidator.normalize(input.path("url").textValue()) == null
                    ? "url 必须是可接受的公开 HTTP 或 HTTPS 网页地址。" : null;
            case AskUserTool.NAME -> AssistantClarification.Question.argumentError(
                    input.path("question").textValue(), input.path("description").textValue(),
                    StreamSupport.stream(input.path("options").spliterator(), false)
                            .map(JsonNode::textValue).toList());
            default -> null;
        };
    }

    private static ToolCallResponse result(String id, String name, String code, String message) {
        var payload = JSON.createObjectNode().put("code", code).put("message", message);
        return ToolCallResponse.builder().toolCallId(id).toolName(name).status("error")
                .content(payload.toString()).build();
    }

    private static ObjectNode readObject(String raw) {
        if (raw == null) return null;
        try {
            return JSON.readTree(raw) instanceof ObjectNode object ? object : null;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private boolean hasInvalidClarification(List<Message> messages) {
        return messages.reversed().stream().filter(AssistantMessage.class::isInstance).map(AssistantMessage.class::cast)
                .findFirst()
                .stream().flatMap(message -> message.getToolCalls().stream())
                .anyMatch(call -> AskUserTool.NAME.equals(call.name()) && validate(call.name(), call.arguments()) != null);
    }

    static boolean correctionExhausted(List<Message> messages) {
        // 一次模型输出的多条工具响应共享一次机会，检查点恢复后也从原消息计算。
        return messages.stream().filter(ToolResponseMessage.class::isInstance).map(ToolResponseMessage.class::cast)
                .filter(result -> result.getResponses().stream().anyMatch(AssistantToolArguments::isRejection))
                .skip(1).findFirst().isPresent();
    }

    private static boolean isRejection(ToolResponseMessage.ToolResponse response) {
        return response.responseData() != null && response.responseData().startsWith(INVALID_RESULT_PREFIX);
    }

    /** 回送错参结果时保留原生工具消息，避免把截断的 JSON 再发给模型供应商。 */
    public static Optional<List<Message>> correctionHistory(List<Message> messages) {
        var rejectedIds = messages.stream().filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast).flatMap(message -> message.getResponses().stream())
                .filter(AssistantToolArguments::isRejection).map(ToolResponseMessage.ToolResponse::id)
                .collect(Collectors.toSet());
        if (rejectedIds.isEmpty()) return Optional.empty();
        return Optional.of(messages.stream().map(message -> {
            if (!(message instanceof AssistantMessage assistant) || !assistant.hasToolCalls()) return message;
            var calls = assistant.getToolCalls().stream()
                    .map(call -> rejectedIds.contains(call.id()) && readObject(call.arguments()) == null
                            ? new AssistantMessage.ToolCall(call.id(), call.type(), call.name(), "{}") : call)
                    .toList();
            if (calls.equals(assistant.getToolCalls())) return message;
            return AssistantMessage.builder().content(assistant.getText()).properties(assistant.getMetadata())
                    .media(assistant.getMedia()).toolCalls(calls).build();
        }).toList());
    }

    /** 无效澄清绕过人工确认节点，交由普通工具节点生成成对的错误结果。 */
    @HookPositions(HookPosition.AFTER_MODEL)
    final class BeforeClarification extends ModelHook {
        @Override
        public String getName() {
            return "validate_before_clarification";
        }

        @Override
        public int getOrder() {
            // Alibaba 以降序执行 AFTER_MODEL Hook，人工确认的默认顺序值为 0。
            return 1;
        }

        @Override
        public List<JumpTo> canJumpTo() {
            return List.of(JumpTo.tool);
        }

        @Override
        public CompletableFuture<Map<String, Object>> afterModel(OverAllState state, RunnableConfig config) {
            var history = state.<List<Message>>value("messages").orElse(List.of());
            boolean bypass = !history.isEmpty() && history.getLast() instanceof AssistantMessage assistant
                    && assistant.hasToolCalls() && (correctionExhausted(history) || hasInvalidClarification(history));
            return CompletableFuture.completedFuture(Map.of("jump_to", bypass ? JumpTo.tool.name() : ""));
        }
    }
}
