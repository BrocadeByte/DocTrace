package com.doctrace.rag.metrics;

import com.doctrace.rag.metrics.collector.LlmUsageCollector;
import com.doctrace.rag.metrics.model.dto.LlmUsageRecordDTO;
import com.doctrace.rag.settings.AiRuntime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** 每次业务请求独享，随模型快照跨线程传递。只保存数值和调用元数据。 */
@Slf4j
public final class RequestMetrics {
    public record Call(String kind, String status, String model, String providerId, String finishReason,
                       Integer input, Integer output, Integer total, Integer cached, Integer reasoning,
                       long durationUs, Long firstUs, Long textUs, Long generationUs, BigDecimal cost) {}
    public record Details(List<Call> calls, Long firstReplyUs, int compactions, long beforeTokens, long afterTokens) {}

    private final long started = System.nanoTime();
    private final List<Call> calls = new ArrayList<>();
    private Long firstReplyUs;
    private int compactions;
    private long beforeTokens, afterTokens;
    private boolean recorded;

    public AiRuntime.Snapshot bind(AiRuntime.Snapshot snapshot) {
        if (snapshot == null || snapshot.chat() == null) return snapshot;
        return new AiRuntime.Snapshot(snapshot.entries(), snapshot.model(),
                new MetricsChatModel(snapshot, this, false), snapshot.vision(), snapshot.web(),
                snapshot.prices(), snapshot.contextBudget());
    }

    public static ChatModel summaryModel(ChatModel chat) {
        return chat instanceof MetricsChatModel measured ? measured.summary() : chat;
    }

    public static void compacted(ChatModel chat, int before, int after) {
        if (chat instanceof MetricsChatModel measured) measured.metrics.compaction(before, after);
    }

    private synchronized void compaction(int before, int after) {
        compactions++;
        beforeTokens += before;
        afterTokens += after;
    }

    public synchronized void reply(String delta) {
        if (firstReplyUs == null && delta != null && !delta.isBlank())
            firstReplyUs = TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - started);
    }

    synchronized void add(Call call) { calls.add(call); }

    public synchronized Details details() {
        return new Details(List.copyOf(calls), firstReplyUs, compactions, beforeTokens, afterTokens);
    }

    public synchronized void finish(LlmUsageCollector collector, String module, String endpoint, Long user,
                                    Long group, Long session, String model, boolean success) {
        if (recorded) return;
        recorded = true;
        try {
            int input = 0, output = 0, total = 0;
            BigDecimal cost = BigDecimal.ZERO;
            for (var call : calls) {
                if (call.total() == null) continue;
                input += call.input();
                output += call.output();
                total += call.total();
                if (call.cost() != null) cost = cost.add(call.cost());
            }
            collector.record(LlmUsageRecordDTO.builder()
                    .userId(user).groupId(group).sessionId(session == null ? null : session.toString())
                    .module(module).endpoint(endpoint).modelName(model).success(success)
                    .latencyMs(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started))
                    .promptTokens(input).completionTokens(output).totalTokens(total).costAmount(cost)
                    .details(details()).build());
        } catch (RuntimeException ex) {
            log.warn("提交用量统计失败，业务请求不受影响", ex);
        }
    }
}
