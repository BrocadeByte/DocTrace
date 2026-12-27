package com.doctrace.rag.assistant.memory;

import com.doctrace.rag.assistant.agent.AssistantToolArguments;
import com.doctrace.rag.metrics.RequestMetrics;
import com.doctrace.rag.common.exception.BusinessException;
import org.springframework.ai.chat.messages.*;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** 包装单次运行使用的模型，在框架已经选好工具之后检查真实 Prompt。 */
final class ContextChatModel implements ChatModel {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ContextChatModel.class);
    private final ChatModel model;
    private final ConversationHistory history;
    private final ContextBudget budget;
    private final ContextTokenMeter meter = new ContextTokenMeter();

    ContextChatModel(ChatModel model, ContextBudget budget, ConversationHistory history) {
        this.model = model;
        this.history = history;
        this.budget = budget;
    }

    @Override public ChatOptions getDefaultOptions() { return model.getDefaultOptions(); }

    @Override public ChatResponse call(Prompt prompt) {
        var prepared = prepare(prompt, null);
        ChatResponse response;
        try {
            response = model.call(prepared);
        } catch (RuntimeException error) {
            if (!overflow(error)) throw error;
            response = model.call(prepare(prompt, prepared));
        }
        meter.record(response);
        return response;
    }

    @Override public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.defer(() -> {
            var prepared = prepare(prompt, null);
            var emitted = new AtomicBoolean();
            return Flux.defer(() -> model.stream(prepared))
                    .doOnNext(chunk -> emitted.set(true))
                    .onErrorResume(error -> !emitted.get() && overflow(error)
                            ? model.stream(prepare(prompt, prepared)) : Flux.error(error))
                    .doOnNext(meter::record);
        });
    }

    private static boolean overflow(Throwable error) {
        for (var t = error; t != null; t = t.getCause()) {
            if (t.getMessage() == null) continue;
            var msg = t.getMessage().toLowerCase(Locale.ROOT);
            if (msg.contains("context_length_exceeded") || msg.contains("maximum context length")
                    || msg.contains("context window exceeded")) return true;
        }
        return false;
    }

    private Prompt prepare(Prompt prompt, Prompt rejected) {
        boolean recovery = rejected != null;
        var original = prompt.getInstructions();
        var runtime = new ArrayList<>(AssistantToolArguments.correctionHistory(original).orElse(original));
        var options = prompt.getOptions();
        int limit = budget.limit(options == null || options.getMaxTokens() == null ? 0 : options.getMaxTokens());
        var request = build(runtime, options);
        int estimate = meter.estimate(request);
        if (recovery || estimate >= limit) {
            if (pruneConsumed(runtime)) {
                request = build(runtime, options);
                int after = meter.estimate(request);
                log.info("assistant context prune reason={} limit={} before={} after={}",
                        recovery ? "overflow" : "threshold", limit, estimate, after);
                estimate = after;
                if (recovery && !rejected.getInstructions().equals(request.getInstructions())) recovery = false;
            }
            // 如果当前轮本身已超限，压缩历史也无济于事，不破坏现有记忆。
            if (new ContextTokenMeter().estimate(new Prompt(runtime, options)) >= limit) throw tooLong();
            int retain = recovery ? 0 : budget.retain();
            while (recovery || estimate >= limit) {
                if (!history.compact(RequestMetrics.summaryModel(model), budget, retain)) {
                    if (retain == 0) throw tooLong();
                    retain = 0;
                    continue;
                }
                request = build(runtime, options);
                int after = meter.estimate(request);
                RequestMetrics.compacted(model, estimate, after);
                log.info("assistant context compact reason={} limit={} before={} after={} retain={}",
                        recovery ? "overflow" : "threshold", limit, estimate, after, retain);
                estimate = after;
                recovery = false;
            }
        }
        meter.start(request);
        return request;
    }

    private BusinessException tooLong() {
        return new BusinessException("上下文超出模型预算，请缩短问题或缩小检索范围");
    }

    private Prompt build(List<Message> runtime, ChatOptions options) {
        int start = 0;
        while (start < runtime.size() && runtime.get(start) instanceof SystemMessage) start++;
        var all = new ArrayList<>(runtime.subList(0, start));
        all.addAll(history.messages());
        all.addAll(runtime.subList(start, runtime.size()));
        return new Prompt(all, options);
    }

    // 只缩减模型已经读过的长工具正文，未读结果、调用 ID 和配对关系保持不变。
    private boolean pruneConsumed(List<Message> runtime) {
        boolean consumed = false;
        boolean changed = false;
        for (int i = runtime.size() - 1; i >= 0; i--) {
            if (runtime.get(i) instanceof AssistantMessage) consumed = true;
            if (!consumed || !(runtime.get(i) instanceof ToolResponseMessage tool)) continue;
            var responses = new ArrayList<ToolResponseMessage.ToolResponse>();
            for (var r : tool.getResponses()) {
                String data = r.responseData();
                if (data != null && data.length() > 4096) {
                    data = data.substring(0, 2048) + "\n[旧工具正文已省略]\n" + data.substring(data.length() - 512);
                    responses.add(new ToolResponseMessage.ToolResponse(r.id(), r.name(), data));
                    changed = true;
                } else responses.add(r);
            }
            runtime.set(i, ToolResponseMessage.builder().responses(responses).metadata(tool.getMetadata()).build());
        }
        return changed;
    }
}
