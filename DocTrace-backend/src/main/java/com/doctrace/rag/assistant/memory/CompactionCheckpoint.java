package com.doctrace.rag.assistant.memory;

import com.doctrace.rag.assistant.model.entity.AssistantSessionContextEntity;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;

/** 只接受新格式。旧维护器的游标可能越过实际总结范围，升级时从消息表重放。 */
public record CompactionCheckpoint(int format, boolean mixed, String summary, int estimatedTokens,
                                   List<Reference> references) {
    /** 保留与回答的关系，不让摘要模型重写数字 ID。 */
    public record Reference(long messageId, long documentId, long chunkId) {}

    public CompactionCheckpoint {
        references = references == null ? List.of() : List.copyOf(references);
    }

    static CompactionCheckpoint create(boolean mixed, String summary) {
        return new CompactionCheckpoint(2, mixed, summary, ContextTokenMeter.text(summary), List.of());
    }

    public static String display(AssistantSessionContextEntity row, ObjectMapper json) {
        var checkpoint = restore(row, json);
        return checkpoint != null ? checkpoint.summary() : row == null ? null : row.getSummaryText();
    }

    static CompactionCheckpoint restore(AssistantSessionContextEntity row, ObjectMapper json) {
        if (row == null || row.getCompactSummary() == null || row.getCompactSummaryBaseMessageId() == null
                || row.getCompactSummaryRangeEndMessageId() == null
                || row.getCompactSummaryRangeEndMessageId() < row.getCompactSummaryBaseMessageId()) return null;
        try {
            var saved = json.readValue(row.getCompactSummary(), CompactionCheckpoint.class);
            if (saved != null && saved.format == 2 && saved.summary != null && !saved.summary.isBlank()) return saved;
        } catch (JsonProcessingException ignored) {
            // 历史版本是纯文本。
        }
        return null;
    }
}
