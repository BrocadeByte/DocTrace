package com.doctrace.rag.qa.rag;

import com.doctrace.rag.qa.model.EvidenceLevel;
import org.springframework.ai.document.Document;

import java.util.List;

/**
 * 检索证据束，封装混合检索的结果。
 * <p>
 * 包含检索到的文档列表、证据充分度等级和对应的回答指导语。
 * </p>
 *
 * @param status 检索结果状态，区分空库、未命中和通道故障
 * @param documents       检索到的文档列表，每个文档包含证据文本和元数据
 * @param evidenceLevel   证据充分度等级，取值见 {@link EvidenceLevel}
 * @param evidenceGuidance 证据指导语，告知大模型当前证据状态下的回答策略
 */
public record RetrievedEvidenceBundle(
        List<Document> documents,
        EvidenceLevel evidenceLevel,
        String evidenceGuidance,
        RetrievalStatus status
) {
    public RetrievedEvidenceBundle(List<Document> documents, EvidenceLevel level, String guidance) {
        this(documents, level, guidance, documents.isEmpty() ? RetrievalStatus.NO_MATCH : RetrievalStatus.SUCCESS);
    }

    public static RetrievedEvidenceBundle empty() {
        return empty(RetrievalStatus.NO_MATCH);
    }

    public static RetrievedEvidenceBundle empty(RetrievalStatus status) {
        return new RetrievedEvidenceBundle(List.of(), EvidenceLevel.NONE, status.message(), status);
    }
}
