package com.doctrace.rag.metrics;

import com.alibaba.cloud.ai.dashscope.spec.DashScopeApiSpec;
import com.doctrace.rag.settings.AiRuntime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.api.OpenAiApi;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.concurrent.TimeUnit;

/** 一次 call 或一次流订阅对应一条模型明细。空包不计首 Token，重复的累计 usage 只取最后一次。 */
@Slf4j
final class MetricsChatModel implements ChatModel {
    private final AiRuntime.Snapshot snapshot;
    final RequestMetrics metrics;
    private final boolean summary;

    MetricsChatModel(AiRuntime.Snapshot snapshot, RequestMetrics metrics, boolean summary) {
        this.snapshot = snapshot;
        this.metrics = metrics;
        this.summary = summary;
    }

    MetricsChatModel summary() { return new MetricsChatModel(snapshot, metrics, true); }

    @Override public ChatOptions getDefaultOptions() { return snapshot.chat().getDefaultOptions(); }

    @Override public ChatResponse call(Prompt prompt) {
        var trace = new Trace(false);
        try {
            var response = snapshot.chat().call(prompt);
            trace.observe(response);
            trace.end("OK");
            return response;
        } catch (RuntimeException ex) {
            trace.end("ERROR");
            throw ex;
        }
    }

    @Override public Flux<ChatResponse> stream(Prompt prompt) {
        return Flux.defer(() -> {
            var trace = new Trace(true);
            return Flux.defer(() -> snapshot.chat().stream(prompt))
                    .contextWrite(ctx -> ctx.put(StreamTiming.class, trace.wire))
                    .doOnNext(trace::observe)
                    .doOnComplete(() -> trace.end("OK"))
                    .doOnError(e -> trace.end("ERROR"))
                    .doOnCancel(() -> trace.end("CANCELLED"));
        });
    }

    private final class Trace {
        final long start = System.nanoTime();
        final boolean stream;
        final StreamTiming wire = new StreamTiming();
        boolean ended, tool;
        int chunks;
        Long first, text;
        String reason, id, model;
        Integer input, output, total, cached, reasoning;

        Trace(boolean stream) { this.stream = stream; }

        private long elapsed() { return TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - start); }

        synchronized void observe(ChatResponse response) {
            if (response == null || ended) return;
            long now = elapsed();
            try {
                var result = response.getResult();
                if (result != null && result.getOutput() != null) {
                    var msg = result.getOutput();
                    boolean visible = present(msg.getText());
                    boolean thinking = present(msg.getMetadata().get("reasoningContent"))
                            || present(msg.getMetadata().get("reasoning_content"));
                    tool |= msg.hasToolCalls();
                    if (stream && (visible || thinking || msg.hasToolCalls())) {
                        chunks++;
                        if (first == null) first = now;
                        if (visible && text == null) text = now;
                    }
                    if (result.getMetadata() != null && present(result.getMetadata().getFinishReason()))
                        reason = result.getMetadata().getFinishReason();
                }
                var metadata = response.getMetadata();
                if (metadata == null) return;
                if (present(metadata.getId())) id = metadata.getId();
                if (present(metadata.getModel())) model = metadata.getModel();
                usage(metadata.getUsage());
            } catch (RuntimeException ex) {
                log.debug("无法读取模型响应统计字段", ex);
            }
        }

        private void usage(Usage u) {
            if (u == null || u.getTotalTokens() == null || u.getTotalTokens() <= 0
                    || u.getPromptTokens() == null || u.getCompletionTokens() == null) return;
            input = u.getPromptTokens();
            output = u.getCompletionTokens();
            total = u.getTotalTokens();
            if (u.getNativeUsage() instanceof OpenAiApi.Usage nativeUsage) {
                if (nativeUsage.promptTokensDetails() != null)
                    cached = nativeUsage.promptTokensDetails().cachedTokens();
                if (nativeUsage.completionTokenDetails() != null)
                    reasoning = nativeUsage.completionTokenDetails().reasoningTokens();
            } else if (u.getNativeUsage() instanceof DashScopeApiSpec.TokenUsage nativeUsage
                    && nativeUsage.promptTokenDetailed() != null) {
                cached = nativeUsage.promptTokenDetailed().cachedTokens();
            }
            if (cached != null && (cached < 0 || cached > input)) cached = null;
        }

        synchronized void end(String status) {
            if (ended) return;
            ended = true;
            long duration = elapsed();
            if (wire.measured()) {
                duration = wire.durationUs();
                first = wire.firstUs();
                text = wire.textUs();
            }
            // 单包、同步、失败、缺用量的请求无法可靠计算流式生成速度。
            Long generation = first != null && chunks > 1 && duration > first && output != null
                    && output > 0 && "OK".equals(status) ? duration - first : null;
            BigDecimal cost = null;
            try {
                if (total != null) cost = snapshot.prices().calculate(snapshot.model(), input, output, cached);
            } catch (RuntimeException e) {
                log.warn("统计费用计算失败", e);
            }
            metrics.add(new RequestMetrics.Call(summary ? "SUMMARY" : tool ? "TOOL" : "CHAT", status,
                    model == null ? snapshot.model() : model, id, reason, input, output, total, cached, reasoning,
                    duration, first, text, generation, cost));
        }
    }

    private static boolean present(Object value) {
        return value instanceof String s && !s.isEmpty();
    }
}
