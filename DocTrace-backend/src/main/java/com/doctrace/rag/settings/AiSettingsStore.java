package com.doctrace.rag.settings;

import com.doctrace.rag.common.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

import static com.doctrace.rag.settings.AiSettings.*;

/** 只存管理员覆盖项。密钥从部署环境注入，审计记录不保存配置内容。 */
@Component
public class AiSettingsStore {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public AiSettingsStore(JdbcTemplate db, ObjectMapper json, @Value("${DOCTRACE_CONFIG_KEY:}") String secret) {
        this.db = db;
        this.json = json;
        if (!secret.isBlank() && !secret.matches("[0-9a-fA-F]{64}"))
            throw new IllegalStateException("DOCTRACE_CONFIG_KEY 格式错误，需 64 位十六进制字符");
        key = secret.isBlank() ? null : new SecretKeySpec(HexFormat.of().parseHex(secret), "AES");
    }

    public boolean writable() { return key != null; }

    public Map<Section, Entry> load() {
        var result = new EnumMap<Section, Entry>(Section.class);
        if (!Boolean.TRUE.equals(db.queryForObject("SELECT to_regclass('ai_service_settings') IS NOT NULL", Boolean.class))) {
            if (!writable()) return result;
            db.execute("""
                CREATE TABLE IF NOT EXISTS ai_service_settings (
                    section varchar(16) PRIMARY KEY, revision bigint NOT NULL,
                    payload bytea, updated_by bigint NOT NULL, updated_at timestamptz NOT NULL DEFAULT now())
                """);
        }
        if (writable()) db.execute("""
                CREATE TABLE IF NOT EXISTS ai_service_settings_audit (
                    section varchar(16) NOT NULL, revision bigint NOT NULL, actor_id bigint NOT NULL,
                    action varchar(16) NOT NULL, created_at timestamptz NOT NULL DEFAULT now(),
                    PRIMARY KEY (section, revision))
                """);
        db.query("SELECT section, revision, payload FROM ai_service_settings", rs -> {
            var section = Section.valueOf(rs.getString(1));
            long revision = rs.getLong(2);
            byte[] bytes = rs.getBytes(3);
            result.put(section, new Entry(revision, bytes == null ? null : decrypt(section, revision, bytes)));
        });
        return result;
    }

    @Transactional
    public void write(Section section, Entry entry, long actor) {
        if (!writable()) throw new BusinessException("请先配置 DOCTRACE_CONFIG_KEY");
        byte[] bytes = entry.value() == null ? null : encrypt(section, entry.revision(), entry.value());
        int changed = entry.revision() == 1
                ? db.update("INSERT INTO ai_service_settings(section,revision,payload,updated_by) VALUES (?,1,?,?) ON CONFLICT DO NOTHING",
                    section.name(), bytes, actor)
                : db.update("UPDATE ai_service_settings SET revision=?,payload=?,updated_by=?,updated_at=now() WHERE section=? AND revision=?",
                    entry.revision(), bytes, actor, section.name(), entry.revision() - 1);
        if (changed != 1) throw new BusinessException("配置已更新，请刷新页面后重试");
        db.update("INSERT INTO ai_service_settings_audit(section,revision,actor_id,action) VALUES (?,?,?,?)",
                section.name(), entry.revision(), actor, bytes == null ? "RESET" : "SAVE");
    }

    private Cipher cipher(int mode, byte[] nonce, Section section, long revision) throws Exception {
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD((section + ":" + revision).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    byte[] encrypt(Section section, long revision, Config value) {
        try {
            byte[] nonce = new byte[12];
            random.nextBytes(nonce);
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, nonce, section, revision).doFinal(json.writeValueAsBytes(value));
            byte[] bytes = Arrays.copyOf(nonce, nonce.length + encrypted.length);
            System.arraycopy(encrypted, 0, bytes, nonce.length, encrypted.length);
            return bytes;
        } catch (Exception ex) { throw new BusinessException("配置加密失败"); }
    }

    Config decrypt(Section section, long revision, byte[] bytes) {
        try {
            var cipher = cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(bytes, 12), section, revision);
            Class<? extends Config> type = section == Section.CONTEXT ? ContextSpec.class : Spec.class;
            return json.readValue(cipher.doFinal(bytes, 12, bytes.length - 12), type);
        } catch (Exception ex) {
            throw new IllegalStateException("无法读取已保存的 AI 配置，请检查原 DOCTRACE_CONFIG_KEY 和数据库备份");
        }
    }
}
