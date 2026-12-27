package com.doctrace.rag.schedule;

import com.doctrace.rag.assistant.generation.AssistantGenerationManager;
import com.doctrace.rag.assistant.generation.GenerationContext;
import com.doctrace.rag.assistant.model.dto.chat.AssistantChatRequest;
import com.doctrace.rag.assistant.model.dto.session.UpdateAssistantSessionRequest;
import com.doctrace.rag.assistant.service.AssistantService;
import com.doctrace.rag.assistant.service.AssistantSessionService;
import com.doctrace.rag.auth.CurrentUserService;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.common.security.AuthenticatedUser;
import com.doctrace.rag.common.security.UserContext;
import com.doctrace.rag.group.service.GroupMembershipService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.concurrent.*;

@Component
public class ScheduleDispatcher {
    private static final Logger log = LoggerFactory.getLogger(ScheduleDispatcher.class);
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ScheduleService schedules;
    private final CurrentUserService users;
    private final GroupMembershipService groups;
    private final AssistantSessionService sessions;
    private final AssistantService assistant;
    private final AssistantGenerationManager manager;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final Semaphore slots = new Semaphore(5);

    public ScheduleDispatcher(JdbcTemplate db, TransactionTemplate tx, ScheduleService schedules,
                              CurrentUserService users, GroupMembershipService groups,
                              AssistantSessionService sessions, AssistantService assistant,
                              AssistantGenerationManager manager) {
        this.db = db;
        this.tx = tx;
        this.schedules = schedules;
        this.users = users;
        this.groups = groups;
        this.sessions = sessions;
        this.assistant = assistant;
        this.manager = manager;
    }

    private record Job(long id, long schedule, long user, Long group) {}

    @Scheduled(fixedDelay = 5000)
    public void dispatch() {
        reconcile();
        tx.executeWithoutResult(ignored -> enqueueDue());
        while (slots.tryAcquire()) {
            boolean submitted = false;
            try {
                var job = claim();
                if (job == null) return;
                workers.execute(() -> {
                    try { execute(job); }
                    finally { UserContext.clear(); slots.release(); }
                });
                submitted = true;
            } finally {
                if (!submitted) slots.release();
            }
        }
    }

    // 只入队一次。错过多期时合并处理，游标直接推进至未来。
    private void enqueueDue() {
        record Due(long id, ScheduleRule rule, Instant at, Long group) {}
        // 和计算下次执行时间使用同一应用时钟，不依赖数据库主机的时间。
        Instant now = Instant.now();
        var due = db.query("""
                select id,rule,next_run_at,group_id from assistant_schedules
                where status='ACTIVE' and not deleted and next_run_at<=?
                order by next_run_at,id limit 20 for update skip locked
                """, (r,i) -> new Due(r.getLong("id"), schedules.parse(r.getString("rule")),
                ScheduleService.instant(r,"next_run_at"), r.getObject("group_id", Long.class)), Timestamp.from(now));
        for (var d : due) {
            var next = d.rule().next(now, d.at());
            var at = Timestamp.from(d.rule().latest(d.at(), next));
            int inserted = db.update("""
                    insert into assistant_schedule_runs(schedule_id,scheduled_at,manual,group_id)
                    values(?,?,false,?) on conflict do nothing
                    """, d.id(), at, d.group());
            if (inserted == 0) {
                db.update("""
                        insert into assistant_schedule_runs(schedule_id,scheduled_at,manual,group_id,status,finished_at,error_message)
                        values(?,?,false,?,'SKIPPED',?,'上次执行尚未结束') on conflict do nothing
                        """, d.id(), at, d.group(), Timestamp.from(now));
            }
            db.update("""
                    update assistant_schedules set next_run_at=?, status=?,revision=revision+? where id=?
                    """, next == null ? null : Timestamp.from(next), next == null ? "ENDED" : "ACTIVE",
                    next == null ? 1 : 0, d.id());
        }
    }

    private Job claim() {
        return db.query("""
                with pending as (
                    select r.id,s.user_id from assistant_schedule_runs r join assistant_schedules s on s.id=r.schedule_id
                    where r.status='PENDING' and not s.deleted
                      and not exists(select 1 from assistant_schedule_runs b join assistant_schedules t on t.id=b.schedule_id
                                     where t.user_id=s.user_id and b.status='RUNNING')
                    order by r.id limit 1 for update of r skip locked
                )
                update assistant_schedule_runs r set status='RUNNING',started_at=?
                from pending p where r.id=p.id returning r.id,r.schedule_id,p.user_id,r.group_id
                """, (r,i) -> new Job(r.getLong(1),r.getLong(2),r.getLong(3),r.getObject(4,Long.class)),
                Timestamp.from(Instant.now()))
                .stream().findFirst().orElse(null);
    }

    private void execute(Job job) {
        boolean authorized = false;
        try {
            var u = users.loadUserById(job.user());
            UserContext.set(new AuthenticatedUser(u.userId(), u.userCode(), u.displayName(), u.systemRole(), u.mustChangePassword()));
            users.requireBusinessUser();
            if (job.group() != null) groups.requireGroupReadable(job.group());
            authorized = true;
            manager.scheduled(() -> tx.execute(ignored -> prepare(job)));
        } catch (RuntimeException e) {
            log.warn("定时任务执行失败 run={} type={}", job.id(), e.getClass().getSimpleName());
            if (!authorized && e instanceof BusinessException) {
                db.update("""
                        update assistant_schedules set status='PAUSED',pause_reason=?,next_run_at=null,revision=revision+1
                        where id=?
                        """, e.getMessage(), job.schedule());
            }
            db.update("""
                    update assistant_schedule_runs set status='FAILED',error_message=?,finished_at=?
                    where id=? and status='RUNNING' and message_id is null
                    """, e instanceof BusinessException ? e.getMessage() : "执行失败，请稍后重试",
                    Timestamp.from(Instant.now()), job.id());
        } finally {
            reconcile();
        }
    }

    // 会话、消息占位和运行记录原子关联。提交后由生成管理器在事务外调用模型。
    private GenerationContext prepare(Job job) {
        var task = schedules.lock(job.user(), job.schedule());
        var d = task.definition();
        Long session = task.sessionId();
        if (session == null) {
            session = sessions.createSession().sessionId();
            sessions.renameSession(session, new UpdateAssistantSessionRequest("定时 · " + d.name()));
            db.update("update assistant_schedules set session_id=? where id=?", session, job.schedule());
        }
        var ctx = assistant.prepare(new AssistantChatRequest(session, d.prompt(), d.toolMode(), d.groupId()));
        if (db.update("""
                update assistant_schedule_runs set session_id=?,message_id=? where id=? and status='RUNNING'
                """, session, ctx.messageId(), job.id()) != 1) throw new BusinessException("执行已过期");
        return ctx;
    }

    // 复用生成管理器的心跳和超时回收，进程在回答落库后退出也能恢复最终状态。
    private void reconcile() {
        Instant now = Instant.now();
        db.update("""
                update assistant_schedule_runs r set status=m.status,finished_at=?,error_message=m.error_message
                from assistant_messages m where r.message_id=m.id and r.status='RUNNING' and m.status<>'GENERATING'
                """, Timestamp.from(now));
        db.update("""
                update assistant_schedule_runs set status='INTERRUPTED',finished_at=?,error_message='执行中断'
                where status='RUNNING' and message_id is null and started_at<?
                """, Timestamp.from(now), Timestamp.from(now.minusSeconds(120)));
    }

    @PreDestroy
    void stop() { workers.shutdownNow(); }
}
