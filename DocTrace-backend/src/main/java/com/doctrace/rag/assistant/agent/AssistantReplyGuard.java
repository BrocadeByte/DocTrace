package com.doctrace.rag.assistant.agent;

import com.alibaba.cloud.ai.graph.agent.interceptor.ModelRequest;
import com.doctrace.rag.common.exception.BusinessException;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** 每轮独立。工具协议只能出现在原生工具调用中，不解析或执行正文里的伪调用。 */
final class AssistantReplyGuard implements Consumer<String> {
    private static final Pattern DSML = Pattern.compile("(?i)<\\s*/?\\s*[|｜][|｜\\s]*DSML");
    private static final String FINAL = """
            本轮工具调用已结束。直接根据本轮已有资料回答原问题，保留有效来源编号。
            资料不足时明确说明限制。不要再调用工具，不要输出工具协议、调用参数或模拟搜索。
            """;
    private final Consumer<String> visible;
    private String pending = "";
    private boolean blocked;
    private ChatModel model;
    private List<Message> messages;

    AssistantReplyGuard(Consumer<String> visible) { this.visible = visible; }

    // 保留模型调用前的消息，含成对的原生工具调用与结果，不含本次异常回答。
    void remember(ChatModel model, ModelRequest request) {
        this.model = model;
        var input = new ArrayList<Message>();
        if (request.getSystemMessage() != null) input.add(request.getSystemMessage());
        input.addAll(request.getMessages());
        this.messages = input;
    }

    static SystemMessage answerOnly(SystemMessage system) {
        return new SystemMessage((system == null ? "" : system.getText()) + "\n" + FINAL);
    }

    @Override
    public void accept(String delta) {
        if (blocked) return;
        String text = pending + delta;
        pending = "";
        int end = text.length();
        for (int i = text.indexOf('<'); i >= 0; i = text.indexOf('<', i + 1)) {
            var marker = DSML.matcher(text).region(i, text.length());
            if (marker.lookingAt()) {
                blocked = true;
                end = i;
                break;
            }
            // 标记可能跨 token。仅暂存仍有可能构成标记的后缀，普通正文继续流式输出。
            if (marker.hitEnd()) {
                pending = text.substring(i);
                end = i;
                break;
            }
        }
        if (end > 0) visible.accept(text.substring(0, end));
    }

    boolean leaked(StringBuilder reply) { return blocked || DSML.matcher(reply).find(); }

    void flush() {
        if (!pending.isEmpty()) visible.accept(pending);
        pending = "";
    }

    /** 只补一次模型生成，不重新跑 Agent、检索或写入新的用户消息。验证通过后由完成帧替换正文。 */
    String retry(boolean streaming, Mono<Boolean> cancel) {
        if (messages == null) throw invalid();
        if (!messages.isEmpty() && messages.getFirst() instanceof SystemMessage system)
            messages.set(0, answerOnly(system));
        else messages.addFirst(answerOnly(null));
        var options = ToolCallingChatOptions.builder().internalToolExecutionEnabled(false).build();
        var prompt = new Prompt(messages, options);
        var text = new StringBuilder();
        if (streaming) {
            model.stream(prompt).takeUntilOther(cancel).doOnNext(chunk -> append(text, chunk)).blockLast();
        } else {
            append(text, model.call(prompt));
        }
        String answer = text.toString().strip();
        if (answer.isEmpty() || DSML.matcher(answer).find() || answer.startsWith("[工具观察]")) throw invalid();
        return answer;
    }

    private static void append(StringBuilder text, ChatResponse chunk) {
        if (chunk.getResult() == null) return;
        var output = chunk.getResult().getOutput();
        if (output.hasToolCalls()) throw invalid();
        text.append(AssistantAgentFacade.normalizeStreamingDelta(output.getText(), text.toString()));
    }

    private static BusinessException invalid() {
        return new BusinessException("模型未能生成有效正文，请稍后重试");
    }
}
