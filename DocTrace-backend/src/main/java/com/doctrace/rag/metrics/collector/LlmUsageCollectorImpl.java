package com.doctrace.rag.metrics.collector;

import com.doctrace.rag.metrics.model.dto.LlmUsageRecordDTO;
import com.doctrace.rag.metrics.model.entity.LlmUsageRecordEntity;
import com.doctrace.rag.metrics.mapper.LlmUsageRecordMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Service
@Slf4j
public class LlmUsageCollectorImpl implements LlmUsageCollector {

    private final LlmUsageRecordMapper llmUsageRecordMapper;

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;

    public LlmUsageCollectorImpl(LlmUsageRecordMapper llmUsageRecordMapper, JdbcTemplate db,
                                 ObjectMapper json, PlatformTransactionManager manager) {
        this.llmUsageRecordMapper = llmUsageRecordMapper;
        this.db = db;
        this.json = json;
        transaction = new TransactionTemplate(manager);
        // 独立明细表让已有请求、费用、排行和历史估算保持原口径。
        try {
            db.execute("""
                    CREATE TABLE IF NOT EXISTS llm_usage_details (
                        record_id bigint PRIMARY KEY REFERENCES llm_usage_records(id) ON DELETE CASCADE,
                        first_reply_us bigint, compactions int NOT NULL,
                        before_tokens bigint NOT NULL, after_tokens bigint NOT NULL,
                        calls jsonb NOT NULL)
                    """);
        } catch (RuntimeException e) {
            log.error("无法初始化用量明细表，请检查数据库权限", e);
        }
    }

    @Async
    @Override
    public void record(LlmUsageRecordDTO record) {
        try {
            LlmUsageRecordEntity entity = toEntity(record);
            var details = record.getDetails();
            var calls = details == null ? null : json.writeValueAsString(details.calls());
            transaction.executeWithoutResult(status -> {
                llmUsageRecordMapper.insert(entity);
                if (details != null) db.update("""
                        INSERT INTO llm_usage_details(record_id,first_reply_us,compactions,before_tokens,after_tokens,calls)
                        VALUES (?,?,?,?,?,?::jsonb)
                        """, entity.getId(), details.firstReplyUs(), details.compactions(),
                        details.beforeTokens(), details.afterTokens(), calls);
            });
            log.debug("LLM 用量记录已保存: module={}, endpoint={}, totalTokens={}",
                    entity.getModule(), entity.getEndpoint(), entity.getTotalTokens());
        } catch (Exception e) {
            // 统计记录不应影响业务主流程，捕获异常后仅记录日志
            log.error("LLM 用量记录保存失败: {}", e.getMessage(), e);
        }
    }

    private LlmUsageRecordEntity toEntity(LlmUsageRecordDTO dto) {
        LlmUsageRecordEntity entity = new LlmUsageRecordEntity();
        entity.setUserId(dto.getUserId());
        entity.setGroupId(dto.getGroupId());
        entity.setModule(dto.getModule());
        entity.setEndpoint(dto.getEndpoint());
        entity.setSessionId(dto.getSessionId());
        entity.setPromptTokens(dto.getPromptTokens());
        entity.setCompletionTokens(dto.getCompletionTokens());
        entity.setTotalTokens(dto.getTotalTokens());
        entity.setIsEstimated(dto.getIsEstimated());
        entity.setCostAmount(dto.getCostAmount());
        entity.setCostCurrency("CNY");
        entity.setLatencyMs(dto.getLatencyMs());
        entity.setSuccess(dto.getSuccess());
        entity.setErrorMessage(dto.getErrorMessage());
        entity.setModelName(dto.getModelName());
        entity.setCreatedAt(LocalDateTime.now());
        return entity;
    }
}
