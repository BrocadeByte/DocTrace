package com.doctrace.rag.assistant.generation;

import com.doctrace.rag.assistant.model.vo.chat.AssistantChatStreamEvent;
import com.doctrace.rag.settings.AiRuntime;
import reactor.core.publisher.Sinks;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/** 每个订阅者只保存自己的字符偏移，慢客户端不会阻塞模型，也不缓存逐 token 事件。 */
final class GenerationTask {
    final GenerationContext context;
    final Sinks.One<Boolean> cancel = Sinks.one();
    final ReentrantLock persistence = new ReentrantLock();
    final AtomicInteger subscribers = new AtomicInteger();
    final long started = System.currentTimeMillis();
    volatile long savedAt = started;
    int savedLength;
    private final StringBuilder buffer = new StringBuilder();
    volatile boolean stopped;
    private boolean frozen;
    // 仅驻留本轮内存。重连时随快照重放，不写入消息表。
    private final java.util.List<String> steps = new java.util.ArrayList<>();
    synchronized void progress(String step) {
        if (frozen) return;
        steps.add(step);
        notifyAll();
    }
    private AssistantChatStreamEvent terminal;

    final com.doctrace.rag.metrics.RequestMetrics metrics = new com.doctrace.rag.metrics.RequestMetrics();
    final AiRuntime.Snapshot models;

    GenerationTask(GenerationContext context, AiRuntime.Snapshot models) {
        this.context = context;
        this.models = metrics.bind(models);
    }

    synchronized void append(String delta) {
        if (frozen) return;
        metrics.reply(delta);
        buffer.append(delta);
        notifyAll();
    }

    synchronized String freeze() {
        frozen = true;
        return buffer.toString();
    }

    synchronized String content() { return buffer.toString(); }

    synchronized void complete(AssistantChatStreamEvent event) {
        terminal = event;
        notifyAll();
    }

    record Frame(int sequence, String text, AssistantChatStreamEvent end, java.util.List<String> steps) {}

    // 在一次同步操作中读取快照和偏移，避免重连窗口内丢字或重复。
    synchronized Frame read(int offset, int seen, AtomicBoolean closed) throws InterruptedException {
        if (offset == buffer.length() && seen == steps.size() && terminal == null && !closed.get()) wait(10000);
        return new Frame(buffer.length(), buffer.substring(Math.max(offset, 0)), terminal, java.util.List.copyOf(steps));
    }
}
