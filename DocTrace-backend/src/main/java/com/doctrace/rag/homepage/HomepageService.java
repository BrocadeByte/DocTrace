package com.doctrace.rag.homepage;

import com.doctrace.rag.common.exception.BusinessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

@Service
public class HomepageService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private volatile boolean initialized;
    private volatile Published cached;

    public HomepageService(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    public record Editor(long revision, long version, boolean draft, Homepage config) {}
    public record Version(long version, String mode, long actor, Instant createdAt, String note) {}
    public record Published(long version, Homepage config) {}

    // 旧部署无需重建数据库。首次管理操作在事务内串行初始化，访客只读。
    private boolean exists() {
        return initialized || Boolean.TRUE.equals(db.queryForObject(
                "SELECT to_regclass('site_homepage') IS NOT NULL", Boolean.class));
    }

    private void ensureSchema() {
        if (exists()) return;
        db.execute("SELECT pg_advisory_xact_lock(482915072)");
        if (exists()) return;
        db.execute("""
                CREATE TABLE site_homepage_history (
                    version bigint PRIMARY KEY, config jsonb NOT NULL, actor bigint NOT NULL,
                    created_at timestamptz NOT NULL DEFAULT now(), note varchar(200) NOT NULL)
                """);
        db.execute("""
                CREATE TABLE site_homepage (
                    id integer PRIMARY KEY CHECK (id = 1), revision bigint NOT NULL DEFAULT 0,
                    published bigint REFERENCES site_homepage_history(version), draft jsonb,
                    updated_by bigint, updated_at timestamptz NOT NULL DEFAULT now())
                """);
        db.update("INSERT INTO site_homepage(id) VALUES (1)");
    }

    @Transactional
    public Editor editor() {
        ensureSchema();
        return db.queryForObject("""
                SELECT s.revision, s.published, s.draft IS NOT NULL, COALESCE(s.draft, h.config)
                FROM site_homepage s LEFT JOIN site_homepage_history h ON h.version = s.published
                """, (rs, row) -> new Editor(rs.getLong(1), rs.getLong(2), rs.getBoolean(3), decode(rs.getString(4))));
    }

    public Published published(long known) {
        if (!exists()) return new Published(0, null);
        initialized = true;
        // 版本未变时不读取大字段。快照只追加，不会因并发发布而读到另一版本的内容。
        long version = db.queryForObject("SELECT COALESCE(published, 0) FROM site_homepage", Long.class);
        if (version == 0 || version == known) return new Published(version, null);
        Published result = cached;
        if (result == null || result.version != version) {
            result = new Published(version, snapshot(version).forVisitor());
            cached = result;
        }
        return result;
    }

    @Transactional
    public List<Version> history(long before) {
        ensureSchema();
        return db.query("""
                SELECT version, config->>'mode', actor, created_at, note FROM site_homepage_history
                WHERE version < ? ORDER BY version DESC LIMIT 20
                """, (rs, row) -> new Version(rs.getLong(1), rs.getString(2), rs.getLong(3),
                rs.getTimestamp(4).toInstant(), rs.getString(5)), before);
    }

    public Homepage snapshot(long version) {
        if (exists()) {
            var values = db.query("SELECT config FROM site_homepage_history WHERE version = ?",
                    (rs, row) -> decode(rs.getString(1)), version);
            if (!values.isEmpty()) return values.getFirst();
        }
        throw new BusinessException("首页版本不存在");
    }

    @Transactional
    public Editor save(long revision, Homepage config, String note, long actor, boolean publish) {
        config.check(publish);
        var payload = encode(config);
        ensureSchema();
        Long current = db.queryForObject("SELECT COALESCE(published, 0) FROM site_homepage FOR UPDATE", Long.class);
        long version = publish ? current + 1 : current;
        int changed = db.update("""
                UPDATE site_homepage SET revision = revision + 1, draft = ?::jsonb, updated_by = ?, updated_at = now()
                WHERE id = 1 AND revision = ?
                """, publish ? null : payload, actor, revision);
        if (changed != 1) throw new BusinessException("首页已被修改，请备份本地内容并重新加载后再操作");
        if (publish) {
            db.update("INSERT INTO site_homepage_history(version, config, actor, note) VALUES (?, ?::jsonb, ?, ?)",
                    version, payload, actor, note == null ? "" : note.strip());
            db.update("UPDATE site_homepage SET published = ? WHERE id = 1", version);
        }
        return new Editor(revision + 1, version, !publish, config);
    }

    @Transactional
    public Editor rollback(long revision, long version, long actor) {
        return save(revision, snapshot(version), "回滚至 V" + version, actor, true);
    }

    private String encode(Homepage config) {
        try {
            String value = json.writeValueAsString(config);
            if (value.getBytes(StandardCharsets.UTF_8).length > 2500000)
                throw new BusinessException("首页配置超过 2.5 MB，请压缩图片或精简内容");
            return value;
        } catch (JsonProcessingException ex) {
            throw new BusinessException("首页配置编码失败", ex);
        }
    }

    private Homepage decode(String value) {
        if (value == null) return null;
        try {
            return json.readValue(value, Homepage.class);
        } catch (JsonProcessingException ex) {
            throw new BusinessException("无法读取首页配置", ex);
        }
    }
}
