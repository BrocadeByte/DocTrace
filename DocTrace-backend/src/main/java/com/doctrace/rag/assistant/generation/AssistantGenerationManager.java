package com.doctrace.rag.assistant.generation;

import com.doctrace.rag.assistant.agent.AssistantAgentFacade;
import com.doctrace.rag.assistant.mapper.AssistantMessageMapper;
import com.doctrace.rag.assistant.memory.AssistantShortTermMemoryMaintenanceService;
import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.doctrace.rag.assistant.model.vo.chat.*;
import com.doctrace.rag.assistant.service.AssistantService;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.common.security.UserContext;
import com.doctrace.rag.metrics.LlmEndpoint;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

@Component
@EnableScheduling
public class AssistantGenerationManager {
    private static final Logger log = LoggerFactory.getLogger(AssistantGenerationManager.class);
    private final ConcurrentMap<String, GenerationTask> tasks = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final AssistantService service;
    private final AssistantMessageMapper messages;
    private final AssistantAgentFacade agent;
    private final AssistantShortTermMemoryMaintenanceService memory;
    private final ConcurrentMap<Long,Integer> counts = new ConcurrentHashMap<>();

    @Value("${doctrace.assistant.generation.max-concurrent-per-user:3}") private int limit;
    @Value("${doctrace.assistant.generation.flush-interval:10s}") private Duration flush;
    @Value("${doctrace.assistant.generation.heartbeat-interval:30s}") private Duration heartbeat;
    @Value("${doctrace.assistant.generation.stale-timeout:120s}") private Duration stale;
    @Value("${doctrace.assistant.generation.max-duration:10m}") private Duration timeout;

    public AssistantGenerationManager(AssistantService service, AssistantMessageMapper messages,
                                      AssistantAgentFacade agent, AssistantShortTermMemoryMaintenanceService memory) {
        this.service = service;
        this.messages = messages;
        this.agent = agent;
        this.memory = memory;
    }

    // 先占并发名额，再进入短事务。事务提交后才向客户端公布任务。
    private GenerationTask begin(Supplier<GenerationContext> prepare) {
        Long user = service.userId();
        counts.compute(user, (key, n) -> {
            if (n != null && n >= limit) throw new BusinessException("同时生成的回答过多，请稍后再试");
            return n == null ? 1 : n+1;
        });
        try {
            var models = service.models();
            var t = new GenerationTask(service.withModels(models, prepare), models);
            if (t.context.runId() == null) release(user);
            else tasks.put(t.context.runId(), t);
            return t;
        } catch (RuntimeException ex) {
            release(user);
            throw ex;
        }
    }

    private void release(Long user) {
        counts.computeIfPresent(user, (id,n) -> n == 1 ? null : n-1);
    }

    public AssistantChatResponse sync(Supplier<GenerationContext> prepare) {
        return generate(begin(prepare), false);
    }

    public SseEmitter start(Supplier<GenerationContext> prepare) {
        var auth = UserContext.get();
        var task = begin(prepare);
        var c = task.context;
        if (c.runId() == null) {
            var emitter = new SseEmitter();
            try {
                emitter.send(SseEmitter.event().name("cancelled").data(Map.of("event","cancelled","clarification",c.confirmation())));
                emitter.complete();
            } catch (IOException e) { emitter.completeWithError(e); }
            return emitter;
        }
        workers.execute(() -> {
            UserContext.set(auth);
            try { generate(task, true); }
            catch (RuntimeException e) {
                if (!task.stopped) log.warn("生成任务失败 {}", c.runId(), e);
            } finally { UserContext.clear(); }
        });
        return subscribe(task, true);
    }

    private AssistantChatResponse generate(GenerationTask task, boolean stream) {
        return service.withModels(task.models, () -> generateBound(task, stream));
    }

    private AssistantChatResponse generateBound(GenerationTask task, boolean stream) {
        var c = task.context;
        var r = c.request();
        boolean ok = false;
        String error = null;
        String reply = null;
        try {
            var result = agent.execute(c.user(), r, c.confirmation(), task::append, task.cancel.asMono(), task::progress);
            reply = result.reply();
            var response = new AssistantChatResponse(r.sessionId(), c.messageId(), reply, r.toolMode(),
                    r.groupId(), result.citations(), result.clarification(), result.webCitations());
            ok = finish(task, "COMPLETED", response, null);
            if (!ok) throw new BusinessException("生成已结束");
            if (result.clarification() == null) {
                try { memory.maintainAfterResponse(r.sessionId(), r.toolMode(), r.groupId(), c.messageId()); }
                catch (Exception e) { log.warn("摘要维护失败 {}", c.runId(), e); }
            }
            return response;
        } catch (RuntimeException ex) {
            error = ex instanceof BusinessException ? ex.getMessage() : "生成失败，请重试";
            finish(task, "FAILED", null, error);
            throw ex;
        } finally {
            service.recordUsage(c.user(), r.groupId(), r.sessionId(),
                    stream ? LlmEndpoint.ASSISTANT_CHAT_STREAM : LlmEndpoint.ASSISTANT_CHAT,
                    r.message(), ok ? reply : task.content(), task.started, ok, error);
        }
    }

    // 每个任务独立串行落库。内容锁与持久化锁分开，慢 SQL 不阻塞其他会话或增量读取。
    private boolean finish(GenerationTask t, String status, AssistantChatResponse response, String error) {
        var c = t.context;
        var r = c.request();
        t.persistence.lock();
        try {
            if (tasks.get(c.runId()) != t) return false;
            String text = t.freeze();
            if (response == null) { t.stopped = !"FAILED".equals(status); t.cancel.tryEmitValue(true); }
            else text = response.reply();
            try {
                Object payload = response == null ? null : response.clarification();
                if (payload == null && r.webSearchEnabled()) {
                    payload = Map.of("webSearchEnabled", true,
                            "webCitations", response == null ? List.of() : response.webCitations());
                } else if (payload == null && r.toolMode() == AssistantToolMode.KB_SEARCH
                        && response != null && !response.citations().isEmpty()) {
                    payload = Map.of("citations", response.citations());
                }
                service.finish(c, status, text, error, payload);
            } catch (RuntimeException ex) {
                // 落库失败也要唤醒订阅者并释放配额，残留的占位消息由心跳回收。
                t.complete(new AssistantChatStreamEvent("error", r.sessionId(), r.toolMode(),
                        r.groupId(), null, c.messageId(), text, List.of(), "保存失败，请刷新会话核对结果", null, List.of()));
                throw ex;
            } finally {
                tasks.remove(c.runId(), t);
                release(c.user());
            }
            t.complete(response != null ? AssistantChatStreamEvent.finish(response) :
                    new AssistantChatStreamEvent(status.toLowerCase(Locale.ROOT), r.sessionId(), r.toolMode(),
                            r.groupId(), null, c.messageId(), text, List.of(), error, null, List.of()));
            return true;
        } finally { t.persistence.unlock(); }
    }

    public String stop(Long session, UUID id) {
        var row = messages.findRun(id.toString());
        if (row == null || !session.equals(row.getSessionId())) throw new BusinessException("任务不存在");
        service.authorize(service.userId(), session, row.getGroupId());
        var task = tasks.get(id.toString());
        if (task != null && finish(task, "STOPPED", null, null)) return "STOPPED";
        var saved = messages.findRun(id.toString());
        if (saved == null || "GENERATING".equals(saved.getStatus())) throw new BusinessException("任务恢复中，请稍后再试");
        return saved.getStatus();
    }

    public SseEmitter reconnect(UUID id) {
        var task = tasks.get(id.toString());
        if (task == null) throw new BusinessException("请重新加载会话");
        var c = task.context;
        service.authorize(c.user(), c.request().sessionId(), c.request().groupId());
        return subscribe(task, false);
    }

    private SseEmitter subscribe(GenerationTask task, boolean initial) {
        var emitter = new SseEmitter(0L);
        var closed = new AtomicBoolean();
        task.subscribers.incrementAndGet();
        Runnable detach = () -> {
            if (closed.compareAndSet(false, true) && task.subscribers.decrementAndGet() == 0
                    && tasks.containsKey(task.context.runId()) && !workers.isShutdown())
                workers.execute(() -> checkpoint(task, true));
        };
        emitter.onCompletion(detach);
        emitter.onTimeout(detach);
        emitter.onError(e -> detach.run());
        // 一个连接一个虚拟线程。写失败只移除该连接，不影响生成线程或其他浏览器。
        workers.execute(() -> {
            var c = task.context;
            var r = c.request();
            int offset = -1;
            int seen = 0;
            try {
                while (!closed.get()) {
                    var frame = task.read(offset, seen, closed);
                    if (closed.get()) break;
                    if (offset < 0 || !frame.text().isEmpty()) {
                        String type = offset < 0 ? (initial ? "start" : "snapshot") : "delta";
                        var data = new HashMap<String,Object>();
                        data.put("event",type);
                        data.put("sessionId",r.sessionId());
                        data.put("messageId",c.messageId());
                        data.put("userMessageId",c.questionId());
                        data.put("runId",c.runId());
                        data.put("toolMode",r.toolMode());
                        data.put("groupId",r.groupId());
                        data.put("sequence",frame.sequence());
                        if (offset < 0) data.put("webSearchEnabled", r.webSearchEnabled());
                        data.put(offset < 0 ? "reply" : "delta",frame.text());
                        emitter.send(SseEmitter.event().name(type).data(data));
                        offset = frame.sequence();
                    } else if (frame.end() == null && frame.steps().size() == seen) {
                        emitter.send(SseEmitter.event().comment("heartbeat"));
                    }
                    if (frame.steps().size() > seen) {
                        seen = frame.steps().size();
                        emitter.send(SseEmitter.event().name("tool").data(Map.of(
                                "event", "tool", "steps", frame.steps(), "runId", c.runId(), "sessionId", r.sessionId())));
                    }
                    if (frame.end() != null) {
                        emitter.send(SseEmitter.event().name(frame.end().event()).data(frame.end()));
                        emitter.complete();
                        break;
                    }
                }
            } catch (IOException | IllegalStateException ignored) {
                // 浏览器刷新或离开页面，无需终止模型。
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                emitter.complete();
            } finally { detach.run(); }
        });
        return emitter;
    }

    private void checkpoint(GenerationTask t, boolean force) {
        if (!t.persistence.tryLock()) return;
        try {
            var id = t.context.runId();
            if (tasks.get(id) != t) return;
            long elapsed = System.currentTimeMillis() - t.savedAt;
            if (!force && elapsed < flush.toMillis()) return;
            var text = t.content();
            if (text.length() == t.savedLength && elapsed < heartbeat.toMillis()) return;
            if (messages.writeRun(id, text, "GENERATING", null, null) == 1) {
                t.savedAt = System.currentTimeMillis();
                t.savedLength = text.length();
            }
        } finally { t.persistence.unlock(); }
    }

    @Scheduled(fixedDelay = 2000)
    public void maintain() {
        tasks.forEach((id,t) -> {
            try {
                if (System.currentTimeMillis()-t.started > timeout.toMillis())
                    finish(t, "INTERRUPTED", null, "生成超时");
                else checkpoint(t, false);
            } catch (RuntimeException ex) { log.warn("保存生成进度失败 {}", id, ex); }
        });
    }

    // 仅回收心跳过期的占位记录，保留最近一次保存的回答。
    @Scheduled(fixedDelay = 30000)
    public void recover() { messages.expireRuns(stale.toSeconds()); }

    @PreDestroy
    public void shutdown() {
        tasks.forEach((id,t) -> {
            try { finish(t, "INTERRUPTED", null, "服务正在关闭"); }
            catch (Exception ex) { log.warn("关闭时保存任务失败 {}", id, ex); }
        });
        workers.shutdown();
    }
}
