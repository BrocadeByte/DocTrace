package com.doctrace.rag.schedule;

import com.doctrace.rag.assistant.model.entity.AssistantMessageEntity;
import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.doctrace.rag.assistant.mapper.AssistantMessageMapper;
import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;
import java.util.UUID;
import com.doctrace.rag.auth.CurrentUserService;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.group.service.GroupMembershipService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
public class ScheduleService {
    public record Definition(String name, String prompt, AssistantToolMode toolMode, Long groupId, ScheduleRule rule) {
        public Definition withGroup(Long group) { return new Definition(name, prompt, toolMode, group, rule); }
    }
    public record Task(long id, long revision, Definition definition, String status, String pauseReason,
                       Instant nextRunAt, Long sessionId, String lastStatus, int unread) {}
    public record Run(long id, Instant scheduledAt, boolean manual, String status, Instant startedAt,
                      Instant finishedAt, Long sessionId, Long messageId, String errorMessage, boolean unread) {}
    public enum Action { CREATE, UPDATE, PAUSE, RESUME, DELETE, RUN }
    public record Change(Action action, Long id, Long revision, Definition definition) {}

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final CurrentUserService users;
    private final GroupMembershipService groups;

    private final AssistantMessageMapper messages;

    public ScheduleService(JdbcTemplate db, ObjectMapper json, CurrentUserService users, GroupMembershipService groups,
                           AssistantMessageMapper messages) {
        this.messages = messages;
        this.db = db;
        this.json = json;
        this.users = users;
        this.groups = groups;
    }

    @PostConstruct
    void initialize() {
        if (!Boolean.TRUE.equals(db.queryForObject("select to_regclass('assistant_schedule_runs') is not null", Boolean.class))) {
            new ResourceDatabasePopulator(new ClassPathResource("assistant-schedules.sql"))
                    .execute(Objects.requireNonNull(db.getDataSource()));
        }
    }

    public Long matchGroup(long user, String name) {
        var ids = db.queryForList("""
                select g.id from groups g join group_memberships m on g.id=m.group_id
                where m.user_id=? and g.status='ACTIVE' and g.group_name=? limit 2
                """, Long.class, user, name);
        return ids.size() == 1 ? ids.getFirst() : null;
    }

    public record Confirmation(long sessionId, UUID runId, boolean approve, Long groupId) {}

    @Transactional
    public void confirm(Confirmation input) {
        long user = users.requireBusinessUser().userId();
        if (messages.lockSession(input.sessionId(), user) == null) throw new BusinessException("会话不存在");
        var row = messages.selectPending(input.sessionId());
        if (row == null) throw new BusinessException("该操作已处理，请刷新");
        try {
            var card = json.readValue(row.getStructuredPayload(), AssistantClarification.class);
            Change change = card.schedule();
            if (change == null || !card.runId().equals(input.runId())) throw new BusinessException("请刷新后再操作");
            if (input.approve()) {
                var def = change.definition();
                if (def.toolMode() == AssistantToolMode.KB_SEARCH && def.groupId() == null)
                    change = new Change(change.action(), change.id(), change.revision(), def.withGroup(input.groupId()));
                apply(change);
            }
            var resolved = card.resolve(input.approve() ? "已确认" : null);
            if (messages.resolvePending(row.getId(), json.writeValueAsString(resolved)) != 1)
                throw new BusinessException("该操作已处理，请刷新");
        } catch (JsonProcessingException e) {
            throw new BusinessException("无法读取任务确认信息", e);
        }
    }

    private static final String TASKS = """
            select s.*,
              coalesce((select status from assistant_schedule_runs where schedule_id=s.id and status in ('PENDING','RUNNING')),
                       (select status from assistant_schedule_runs where schedule_id=s.id order by id desc limit 1)) last_status,
              (select count(*) from assistant_schedule_runs where schedule_id=s.id
               and finished_at is not null and read_at is null) unread
            from assistant_schedules s where not deleted and user_id=?
            """;

    public List<Task> list() { return listFor(users.requireBusinessUser().userId()); }

    // 工具回调可能不在 HTTP 线程上，用户 ID 只取自已鉴权的生成上下文。
    public List<Task> listFor(long user) {
        return db.query(TASKS + " order by id desc", this::map, user);
    }

    Task lock(long user, long id) {
        // 先锁任务行，再读取执行状态，避免等待行锁期间读取到旧的子查询快照。
        db.queryForList("select id from assistant_schedules where user_id=? and id=? for update", Long.class, user, id);
        return db.query(TASKS + " and id=?", this::map, user, id).stream()
                .findFirst().orElseThrow(() -> new BusinessException("任务不存在"));
    }

    private Task map(ResultSet row, int index) throws SQLException {
        var def = new Definition(row.getString("name"), row.getString("prompt"),
                AssistantToolMode.valueOf(row.getString("tool_mode")), row.getObject("group_id", Long.class),
                parse(row.getString("rule")));
        return new Task(row.getLong("id"), row.getLong("revision"), def, row.getString("status"),
                row.getString("pause_reason"), instant(row,"next_run_at"), row.getObject("session_id", Long.class),
                row.getString("last_status"), row.getInt("unread"));
    }

    static Instant instant(ResultSet row, String key) throws SQLException {
        Timestamp value = row.getTimestamp(key);
        return value == null ? null : value.toInstant();
    }

    ScheduleRule parse(String rule) {
        try { return json.readValue(rule, ScheduleRule.class); }
        catch (JsonProcessingException e) { throw new BusinessException("无效的时间规则", e); }
    }

    private String encode(ScheduleRule rule) {
        try { return json.writeValueAsString(rule); }
        catch (JsonProcessingException e) { throw new BusinessException("无法保存时间规则", e); }
    }

    private void validate(Definition d) {
        if (d == null || d.name() == null || d.name().isBlank() || d.name().length() > 100 ||
                d.prompt() == null || d.prompt().isBlank() || d.prompt().length() > 4000 ||
                d.rule() == null || d.toolMode() == null) throw new BusinessException("请填写有效的名称、指令、模式和时间");
        if (d.toolMode() == AssistantToolMode.KB_SEARCH) {
            if (d.groupId() == null) throw new BusinessException("请选择知识库");
            groups.requireGroupReadable(d.groupId());
        } else if (d.groupId() != null) throw new BusinessException("普通对话不能指定知识库");
    }

    @Transactional
    public void apply(Change change) {
        long user = users.requireBusinessUser().userId();
        var action = change.action();
        var d = change.definition();
        if (action == null) throw new BusinessException("请选择任务操作");
        if (action == Action.CREATE) {
            validate(d);
            db.update("""
                    insert into assistant_schedules(user_id,name,prompt,tool_mode,group_id,rule,next_run_at)
                    values(?,?,?,?,?,?::jsonb,?)
                    """, user, d.name().strip(), d.prompt().strip(), d.toolMode().name(), d.groupId(),
                    encode(d.rule()), Timestamp.from(d.rule().next(Instant.now(), null)));
            return;
        }
        if (change.id() == null) throw new BusinessException("请选择任务");
        long id = change.id();
        var task = lock(user, id);
        if (!Objects.equals(change.revision(), task.revision())) throw new BusinessException("任务已变更，请刷新后重试");
        boolean busy = "RUNNING".equals(task.lastStatus()) || "PENDING".equals(task.lastStatus());
        if (busy && action != Action.PAUSE) throw new BusinessException("请等待本次执行结束");
        switch (action) {
            case UPDATE -> {
                validate(d);
                var old = task.definition();
                boolean paused = "PAUSED".equals(task.status());
                var next = d.rule().equals(old.rule()) && task.nextRunAt() != null
                        ? task.nextRunAt() : d.rule().next(Instant.now(), null);
                db.update("""
                        update assistant_schedules set name=?,prompt=?,tool_mode=?,group_id=?,rule=?::jsonb,
                          session_id=?,status=?,next_run_at=?,revision=revision+1 where id=?
                        """, d.name().strip(), d.prompt().strip(), d.toolMode().name(), d.groupId(), encode(d.rule()),
                        Objects.equals(old.groupId(), d.groupId()) ? task.sessionId() : null,
                        paused ? "PAUSED" : "ACTIVE", paused ? null : Timestamp.from(next), id);
            }
            case DELETE -> db.update("update assistant_schedules set deleted=true,next_run_at=null where id=?", id);
            case PAUSE -> {
                if (!"ACTIVE".equals(task.status())) throw new BusinessException("任务未启用");
                db.update("""
                        update assistant_schedule_runs set status='SKIPPED',finished_at=?,error_message='已暂停'
                        where schedule_id=? and status='PENDING' and not manual
                        """, Timestamp.from(Instant.now()), id);
                db.update("""
                        update assistant_schedules set status='PAUSED',next_run_at=null,revision=revision+1 where id=?
                        """, id);
            }
            case RESUME -> {
                if (!"PAUSED".equals(task.status())) throw new BusinessException("任务未暂停");
                validate(task.definition());
                db.update("""
                        update assistant_schedules set status='ACTIVE',pause_reason=null,next_run_at=?,revision=revision+1
                        where id=?
                        """, Timestamp.from(task.definition().rule().next(Instant.now(), null)), id);
            }
            case RUN -> {
                validate(task.definition());
                db.update("""
                        insert into assistant_schedule_runs(schedule_id,scheduled_at,manual,group_id)
                        values(?,?,true,?)
                        """, id, Timestamp.from(Instant.now()), task.definition().groupId());
            }
        }
    }

    public List<Run> history(long id) {
        return db.query("""
                select r.* from assistant_schedule_runs r join assistant_schedules s on s.id=r.schedule_id
                where s.user_id=? and not s.deleted and s.id=? order by r.id desc limit 100
                """, (r,i) -> new Run(r.getLong("id"), instant(r,"scheduled_at"), r.getBoolean("manual"),
                r.getString("status"), instant(r,"started_at"), instant(r,"finished_at"),
                r.getObject("session_id", Long.class), r.getObject("message_id", Long.class),
                r.getString("error_message"), r.getTimestamp("read_at") == null && r.getTimestamp("finished_at") != null),
                users.requireBusinessUser().userId(), id);
    }

    public AssistantMessageEntity result(long id) {
        var user = users.requireBusinessUser().userId();
        var run = db.query("""
                select m.run_id::text,r.group_id from assistant_schedule_runs r
                join assistant_schedules s on r.schedule_id=s.id
                join assistant_messages m on m.id=r.message_id and m.session_id=r.session_id
                where r.id=? and s.user_id=? and not s.deleted and r.finished_at is not null
                """, (r,i) -> {
            Long group = r.getObject("group_id", Long.class);
            if (group != null) groups.requireGroupReadable(group);
            return r.getString("run_id");
        }, id, user).stream().findFirst().orElseThrow(() -> new BusinessException("执行结果不存在"));
        var message = messages.findRun(run);
        if (message == null) throw new BusinessException("执行结果不存在");
        return message;
    }

    public int unread() {
        return db.queryForObject("""
                select count(*) from assistant_schedule_runs r join assistant_schedules s on s.id=r.schedule_id
                where s.user_id=? and not s.deleted and r.finished_at is not null and r.read_at is null
                """, Integer.class, users.requireBusinessUser().userId());
    }

    public void read(long id, long through) {
        db.update("""
                update assistant_schedule_runs r set read_at=? from assistant_schedules s
                where s.user_id=? and s.id=? and r.schedule_id=s.id and r.id<=?
                  and r.finished_at is not null and r.read_at is null
                """, Timestamp.from(Instant.now()), users.requireBusinessUser().userId(), id, through);
    }
}
