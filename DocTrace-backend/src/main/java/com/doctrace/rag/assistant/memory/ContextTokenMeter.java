package com.doctrace.rag.assistant.memory;

import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** 每次运行独有。仅在消息前缀及工具描述仍然相同时复用上一次 usage。 */
final class ContextTokenMeter {
    private List<Message> previous = List.of();
    private String definitions;
    private int total;

    static int text(String value) {
        return value == null ? 0 : (value.getBytes(StandardCharsets.UTF_8).length + 3) / 4;
    }

    static int size(Message message) {
        int count = 6 + text(message.getText());
        if (message instanceof AssistantMessage assistant) {
            for (var call : assistant.getToolCalls())
                count += 12 + text(call.id()) + text(call.name()) + text(call.arguments());
        }
        if (message instanceof ToolResponseMessage tool) {
            for (var response : tool.getResponses())
                count += 8 + text(response.id()) + text(response.name()) + text(response.responseData());
        }
        return count;
    }

    private static String tools(Prompt prompt) {
        var schema = new StringBuilder();
        if (prompt.getOptions() instanceof ToolCallingChatOptions options && options.getToolCallbacks() != null) {
            for (var cb : options.getToolCallbacks()) {
                var def = cb.getToolDefinition();
                schema.append(def.name()).append(':').append(def.description()).append(':')
                        .append(def.inputSchema()).append('\n');
            }
        }
        return schema.toString();
    }

    int estimate(Prompt prompt) {
        var messages = prompt.getInstructions();
        var schema = tools(prompt);
        int n = previous.size();
        // total 已包含刚生成的 assistant 消息，不能把工具调用参数再加一次。
        if (total > 0 && messages.size() > n && messages.get(n) instanceof AssistantMessage
                && schema.equals(definitions) && previous.equals(messages.subList(0, n))) {
            return total + messages.subList(n + 1, messages.size()).stream().mapToInt(ContextTokenMeter::size).sum();
        }
        return 8 + text(schema) + messages.stream().mapToInt(ContextTokenMeter::size).sum();
    }

    void start(Prompt prompt) {
        total = 0;
        previous = List.copyOf(prompt.getInstructions());
        definitions = tools(prompt);
    }

    void record(ChatResponse response) {
        var meta = response.getMetadata();
        if (meta != null && meta.getUsage() != null) {
            Integer reported = meta.getUsage().getTotalTokens();
            if (reported != null && reported > 0) total = reported;
        }
    }
}
