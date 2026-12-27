package com.doctrace.rag.metrics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import reactor.core.publisher.Mono;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.TimeUnit;

/** 在 Spring AI 合并分片前记录 OpenAI 兼容 SSE 的到达时间，不移动读取游标，不保留正文。 */
public final class StreamTiming {
    private long start;
    private volatile long first, text, last;
    private boolean skip;
    private final ByteArrayOutputStream line = new ByteArrayOutputStream(512);

    public static ExchangeFilterFunction observe(ObjectMapper json) {
        return (request, next) -> Mono.deferContextual(ctx -> {
            StreamTiming timing = ctx.getOrDefault(StreamTiming.class, null);
            if (timing == null) return next.exchange(request);
            timing.start = System.nanoTime();
            return next.exchange(request).map(response -> {
                if (!response.headers().contentType().map(MediaType.TEXT_EVENT_STREAM::isCompatibleWith).orElse(false))
                    return response;
                return response.mutate().body(body -> body.doOnNext(buf -> timing.observe(buf, json))).build();
            });
        });
    }

    private void observe(DataBuffer buf, ObjectMapper json) {
        long now = System.nanoTime();
        last = now;
        if (text != 0 || skip) return;
        try {
            for (int pos = buf.readPosition(); pos < buf.writePosition() && text == 0; pos++) {
                byte b = buf.getByte(pos);
                if (b == '\n') {
                    if (line.size() > 5) parse(line.toByteArray(), json, now);
                    line.reset();
                } else if (line.size() < 65536) {
                    line.write(b);
                } else {
                    skip = true;
                    break;
                }
            }
        } catch (Exception ignored) {
            // 非标准流退回到 ChatResponse 计时，绝不干扰原始流。
            skip = true;
        }
    }

    private void parse(byte[] bytes, ObjectMapper json, long now) throws java.io.IOException {
        if (bytes[0] != 'd' || bytes[1] != 'a' || bytes[2] != 't' || bytes[3] != 'a' || bytes[4] != ':') return;
        int i = 5;
        while (i < bytes.length && bytes[i] <= ' ') i++;
        if (i == bytes.length || bytes[i] != '{') return;
        JsonNode delta = json.readTree(bytes, i, bytes.length - i).path("choices").path(0).path("delta");
        if (!delta.path("content").asText("").isEmpty()) text = now;
        if (first == 0 && (text != 0 || !delta.path("reasoning_content").asText("").isEmpty()
                || !delta.path("tool_calls").isEmpty())) first = now;
    }

    boolean measured() { return first != 0; }
    long firstUs() { return TimeUnit.NANOSECONDS.toMicros(first - start); }
    Long textUs() { return text == 0 ? null : TimeUnit.NANOSECONDS.toMicros(text - start); }
    long durationUs() { return TimeUnit.NANOSECONDS.toMicros(last - start); }
}
