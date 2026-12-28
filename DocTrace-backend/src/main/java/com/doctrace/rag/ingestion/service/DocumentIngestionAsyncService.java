package com.doctrace.rag.ingestion.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.doctrace.rag.common.enums.DocumentStatus;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.document.mapper.DocumentMapper;
import com.doctrace.rag.document.model.entity.DocumentEntity;
import com.doctrace.rag.ingestion.mapper.DocumentChunkMapper;
import com.doctrace.rag.ingestion.model.entity.DocumentChunkEntity;
import com.doctrace.rag.ingestion.vector.VectorIngestionService;
import com.doctrace.rag.engine.elasticsearch.ElasticsearchChunkIndexService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 异步文档 ETL（提取-转换-加载）服务。
 *
 * <p>负责在文档上传完成后异步执行以下流程：
 * <ol>
 *   <li>清理上一次处理的中间产物（chunk、向量、ES 索引）</li>
 *   <li>调用 {@link DocumentIngestionProcessor} 进行文档解析和分块</li>
 *   <li>将分块索引同步至 Elasticsearch</li>
 *   <li>将文档状态更新为 READY</li>
 * </ol>
 *
 * <p>只在 ES 客户端重试临时故障，避免重复执行解析和向量化。
 *
 * @author DocTrace-RAG Team
 * @since 1.0.0
 */
@Service
@Slf4j
public class DocumentIngestionAsyncService {

    /** 失败原因字段最大长度 */
    private static final int FAILURE_REASON_MAX_LENGTH = 512;

    /** 文档数据访问 */
    private final DocumentMapper documentMapper;
    /** 文档分块处理引擎 */
    private final DocumentIngestionProcessor documentIngestionProcessor;
    /** 文档分块数据访问 */
    private final DocumentChunkMapper documentChunkMapper;
    /** 向量导入服务 */
    private final VectorIngestionService vectorIngestionService;
    /** Elasticsearch chunk 索引服务 */
    private final ElasticsearchChunkIndexService elasticsearchChunkIndexService;

    /**
     * 构造异步 ETL 服务，注入所有依赖。
     *
     * @param documentMapper                 文档数据访问层
     * @param documentIngestionProcessor     文档分块处理引擎
     * @param documentChunkMapper            文档分块数据访问层
     * @param vectorIngestionService         向量导入服务
     * @param elasticsearchChunkIndexService ES chunk 索引服务
     */
    public DocumentIngestionAsyncService(
            DocumentMapper documentMapper,
            DocumentIngestionProcessor documentIngestionProcessor,
            DocumentChunkMapper documentChunkMapper,
            VectorIngestionService vectorIngestionService,
            ElasticsearchChunkIndexService elasticsearchChunkIndexService
    ) {
        this.documentMapper = documentMapper;
        this.documentIngestionProcessor = documentIngestionProcessor;
        this.documentChunkMapper = documentChunkMapper;
        this.vectorIngestionService = vectorIngestionService;
        this.elasticsearchChunkIndexService = elasticsearchChunkIndexService;
    }

    /**
     * 异步执行文档 ETL 流程。
     *
     * @param documentId 文档 ID
     * @param groupId    文档所属群组 ID
     * @throws BusinessException 文档不存在或状态更新失败时抛出
     */
    @Transactional
    public void ingestDocument(Long documentId, Long groupId) {
        DocumentEntity document = requireDocument(documentId, groupId);
        log.info("开始异步执行文档ETL: documentId={}, groupId={}", documentId, groupId);
        cleanupProcessingArtifacts(documentId);
        documentIngestionProcessor.process(documentId, groupId);
        syncSearchIndex(document);
        if (!markDocumentStatus(documentId, groupId, DocumentStatus.READY, null)) {
            throw new BusinessException("文档处理状态已变更");
        }
        log.info("异步文档ETL完成: documentId={}, groupId={}, status={}", documentId, groupId, DocumentStatus.READY.name());
    }

    /** 在处理事务回滚后单独提交失败状态，不依赖 ES 或向量服务可用。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recover(RuntimeException exception, Long documentId, Long groupId) {
        String reason = exception instanceof BusinessException ? exception.getMessage() : "文档处理失败，请重试";
        if (!markDocumentStatus(documentId, groupId, DocumentStatus.FAILED, truncateFailureReason(reason))) {
            log.warn("跳过已删除或状态已变更的文档: documentId={}, groupId={}", documentId, groupId);
        }
    }

    /**
     * 查询文档实体，不存在时抛出异常。
     *
     * @param documentId 文档 ID
     * @param groupId    文档所属群组 ID
     * @return 文档实体
     * @throws BusinessException 文档不存在时抛出
     */
    private DocumentEntity requireDocument(Long documentId, Long groupId) {
        DocumentEntity document = documentMapper.selectByIdAndGroupId(documentId, groupId);
        if (document == null) {
            throw new BusinessException("待处理文档不存在");
        }
        if (!DocumentStatus.PROCESSING.name().equals(document.getStatus())) {
            throw new BusinessException("文档处理状态已变更");
        }
        return document;
    }

    /**
     * 清理上一次处理遗留的中间产物。
     *
     * <p>清理失败则终止，避免旧索引混入结果或继续调用向量模型。
     *
     * @param documentId 文档 ID
     */
    private void cleanupProcessingArtifacts(Long documentId) {
        log.info("开始清理上次处理中间产物: documentId={}", documentId);
        elasticsearchChunkIndexService.deleteDocumentChunks(documentId);
        documentChunkMapper.deleteByDocumentId(documentId);
        vectorIngestionService.deleteDocumentVectors(documentId);
        log.info("中间产物清理完成: documentId={}", documentId);
    }

    /**
     * 将文档的分块数据同步到 Elasticsearch 搜索索引。
     *
     * @param document 文档实体
     */
    private void syncSearchIndex(DocumentEntity document) {
        log.info("开始同步ES搜索索引: documentId={}, fileName={}", document.getId(), document.getFileName());
        List<DocumentChunkEntity> chunks = documentChunkMapper.selectByDocumentId(document.getId());
        elasticsearchChunkIndexService.indexReadyChunks(document.getFileName(), chunks);
        log.info("ES搜索索引同步完成: documentId={}, indexedChunks={}", document.getId(), chunks.size());
    }

    private boolean markDocumentStatus(Long documentId, Long groupId, DocumentStatus status, String reason) {
        LocalDateTime now = LocalDateTime.now();
        return documentMapper.update(null, new LambdaUpdateWrapper<DocumentEntity>()
                .eq(DocumentEntity::getId, documentId)
                .eq(DocumentEntity::getGroupId, groupId)
                .eq(DocumentEntity::getDeleted, false)
                .eq(DocumentEntity::getStatus, DocumentStatus.PROCESSING.name())
                .set(DocumentEntity::getStatus, status.name())
                .set(DocumentEntity::getFailureReason, reason)
                .set(DocumentEntity::getProcessedAt, now)
                .set(DocumentEntity::getUpdatedAt, now)
        ) == 1;
    }

    /**
     * 截断失败原因字符串至最大长度，空值返回默认消息。
     *
     * @param failureReason 原始失败原因
     * @return 截断后的失败原因
     */
    private String truncateFailureReason(String failureReason) {
        if (failureReason == null || failureReason.isBlank()) {
            return "文档处理失败";
        }
        return failureReason.length() <= FAILURE_REASON_MAX_LENGTH
                ? failureReason
                : failureReason.substring(0, FAILURE_REASON_MAX_LENGTH);
    }
}
