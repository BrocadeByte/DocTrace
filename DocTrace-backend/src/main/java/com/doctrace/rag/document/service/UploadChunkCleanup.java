package com.doctrace.rag.document.service;

import com.doctrace.rag.document.mapper.DocumentUploadChunkMapper;
import com.doctrace.rag.document.mapper.DocumentUploadSessionMapper;
import com.doctrace.rag.document.model.entity.DocumentUploadChunkEntity;
import com.doctrace.rag.document.model.entity.DocumentUploadSessionEntity;
import com.doctrace.rag.engine.storage.ObjectStorageService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

/** 仅清理已提交完成或已失效的上传分片，保留会话供重复完成请求查询。 */
@Slf4j
@Component
@EnableScheduling
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "storage.minio", name = {"endpoint", "access-key", "secret-key"})
public class UploadChunkCleanup {
    private final DocumentUploadSessionMapper sessions;
    private final DocumentUploadChunkMapper chunks;
    private final ObjectStorageService storage;
    private final TransactionTemplate transactions;

    @Scheduled(initialDelayString = "${argus.upload.cleanup-delay:PT5M}",
               fixedDelayString = "${argus.upload.cleanup-delay:PT5M}")
    public void cleanUp() {
        LocalDateTime now = LocalDateTime.now();
        for (String uploadId : sessions.selectCleanupCandidates(now)) {
            try {
                transactions.executeWithoutResult(tx -> cleanSession(uploadId, now));
            } catch (RuntimeException e) {
                log.warn("清理上传会话失败，将稍后重试: uploadId={}", uploadId, e);
            }
        }
    }

    void cleanSession(String uploadId, LocalDateTime now) {
        DocumentUploadSessionEntity session = sessions.lockForCleanup(uploadId, now);
        if (session == null) return;
        String status = "COMPLETED".equals(session.getStatus()) ? "COMPLETED" : "EXPIRED";
        sessions.update(null, new LambdaUpdateWrapper<DocumentUploadSessionEntity>()
                .eq(DocumentUploadSessionEntity::getUploadId, uploadId)
                .set(DocumentUploadSessionEntity::getStatus, status)
                .set(DocumentUploadSessionEntity::getUpdatedAt, now));

        for (DocumentUploadChunkEntity chunk : chunks.selectByUploadId(uploadId)) {
            // 从会话构造受限路径，绝不以合并文件或其他文档作为删除目标。
            String key = DocumentUploadService.buildChunkObjectKey(
                    session.getGroupId(), uploadId, chunk.getChunkIndex());
            try {
                storage.deleteObject(session.getStorageBucket(), key);
            } catch (RuntimeException e) {
                // 保留元数据，下一轮可安全地重复删除已清理的对象。
                log.warn("清理分片失败，将稍后重试: key={}", key, e);
                return;
            }
        }
        chunks.delete(new LambdaQueryWrapper<DocumentUploadChunkEntity>()
                .eq(DocumentUploadChunkEntity::getUploadId, uploadId));
    }
}
