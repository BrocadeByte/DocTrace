package com.doctrace.rag.assistant.agent;

import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.checkpoint.Checkpoint;
import com.alibaba.cloud.ai.graph.checkpoint.savers.postgresql.PostgresSaver;
import com.doctrace.rag.common.exception.BusinessException;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.UUID;

/**
 * 每次仅转存 askUser 前的可恢复快照。其余执行步骤仍在本轮内存中，
 * 避免将知识库原文写入快照或让一次失败重试覆盖等待点。
 */
@Component
public class AssistantCheckpointStore {
    private final DataSourceProperties database;

    public AssistantCheckpointStore(DataSourceProperties database) {
        this.database = database;
    }

    public static String thread(Long userId, Long sessionId, UUID runId) {
        return "user:%d:session:%d:run:%s".formatted(userId, sessionId, runId);
    }

    // 1.1.2.0 的 PostgresSaver 内含按线程缓存，每次独立读取以免复用失效快照。
    private PostgresSaver saver() {
        URI url = URI.create(database.determineUrl().substring("jdbc:".length()));
        return PostgresSaver.builder()
                .host(url.getHost()).port(url.getPort() < 0 ? 5432 : url.getPort())
                .database(url.getPath().substring(1))
                .user(database.determineUsername()).password(database.determinePassword())
                .createTables(false).dropTablesFirst(false).build();
    }

    public void save(RunnableConfig config, Checkpoint checkpoint) {
        try {
            saver().put(config, checkpoint);
        } catch (Exception ex) {
            throw new BusinessException("保存确认进度失败，请检查快照表配置", ex);
        }
    }

    public Checkpoint load(RunnableConfig config) {
        return saver().get(config).orElseThrow(() -> new BusinessException("确认进度已失效，请重新提问"));
    }
}
