package com.doctrace.rag.document.service;

import com.doctrace.rag.common.enums.DocumentStatus;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.document.mapper.DocumentMapper;
import com.doctrace.rag.document.model.entity.DocumentEntity;
import com.doctrace.rag.document.model.vo.DocumentPreviewVO;
import com.doctrace.rag.engine.storage.ObjectStorageService;
import com.doctrace.rag.group.service.GroupMembershipService;
import com.doctrace.rag.ingestion.mapper.DocumentChunkMapper;
import com.doctrace.rag.ingestion.service.pipeline.parser.DocumentParserFactory;
import com.doctrace.rag.ingestion.service.pipeline.parser.VisionSession;
import com.doctrace.rag.ingestion.service.pipeline.reader.StoredObjectDocumentReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 文档预览服务。
 */
@Service
public class DocumentPreviewService {

    private static final Logger log = LoggerFactory.getLogger(DocumentPreviewService.class);

    private final DocumentMapper documentMapper;
    private final GroupMembershipService groupMembershipService;
    private final ObjectStorageService storageService;
    private final DocumentParserFactory parserFactory;
    private final DocumentChunkMapper chunkMapper;

    public DocumentPreviewService(DocumentMapper documentMapper,
            GroupMembershipService groupMembershipService,
            ObjectStorageService storageService,
            DocumentParserFactory parserFactory, DocumentChunkMapper chunkMapper) {
        this.chunkMapper = chunkMapper;
        this.documentMapper = documentMapper;
        this.groupMembershipService = groupMembershipService;
        this.storageService = storageService;
        this.parserFactory = parserFactory;
    }

    /**
     * 返回完整文本预览，优先复用已解析的图文内容。
     *
     * <p>
     * Markdown 保留源码。PDF、DOCX 优先复用图文切片，旧文档和 TXT 读取原件。
     * 需群组成员权限，文档必须处于 READY 状态。
     */
    public DocumentPreviewVO previewDocument(Long userId, Long groupId, Long documentId) {
        requireGroupId(groupId);
        groupMembershipService.requireGroupReadable(groupId);
        DocumentEntity document = loadDocument(documentId, groupId);

        log.info("读取完整文档内容: documentId={}, fileName={}", documentId, document.getFileName());

        String fullText = "";
        if ("docx".equalsIgnoreCase(document.getFileExt()) || "pdf".equalsIgnoreCase(document.getFileExt())) {
            fullText = parsedPreview(groupId, documentId);
        }
        if ("md".equalsIgnoreCase(document.getFileExt())) {
            // Markdown 文件：返回原始 Markdown 源码，交由前端 marked.js 渲染，保留标题、列表、粗体等格式
            fullText = readRawContent(document);
        } else if (fullText.isBlank()) {
            // 旧文档和 TXT 从原件提取纯文本。
            StoredObjectDocumentReader reader = new StoredObjectDocumentReader(storageService, parserFactory, document);
            // 预览只读取本地内容，避免每次打开文件都把图片重复发送给模型。
            List<Document> parsedDocuments = reader.read(VisionSession.local());
            fullText = parsedDocuments.stream()
                    .map(Document::getText)
                    .filter(text -> text != null && !text.isBlank())
                    .collect(Collectors.joining("\n"));
        }

        if (fullText.isBlank()) {
            throw new BusinessException("文档解析后无文本内容");
        }

        DocumentPreviewVO preview = new DocumentPreviewVO();
        preview.setDocumentId(document.getId());
        preview.setFileName(document.getFileName());
        preview.setPreviewText(fullText);
        return preview;
    }

    /**
     * 直接从对象存储读取 Markdown 文件的原始内容（不做任何语法剥离）。
     *
     * <p>
     * 读取的文件内容以 UTF-8 解码后原样返回，保留所有 Markdown 语法标记
     * （标题 #、粗体 **、列表 -、代码块 ``` 等），供前端 marked.js 渲染。
     * </p>
     *
     * @param document 文档实体（需包含 storageBucket / storageObjectKey）
     * @return 原始 Markdown 文本内容
     * @throws BusinessException 当读取存储失败时抛出
     */
    private String readRawContent(DocumentEntity document) {
        String bucket = resolveBucket(document);
        String objectKey = document.getStorageObjectKey();
        try (InputStream inputStream = storageService.getObject(bucket, objectKey)) {
            byte[] bytes = inputStream.readAllBytes();
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("读取 Markdown 原始文件失败", e);
        }
    }

    /** 按原文偏移移除重复的表头和重叠区，保留已经入库的图片描述，不再次调用视觉服务。 */
    private String parsedPreview(Long groupId, Long documentId) {
        var chunks = chunkMapper.selectReadyActiveChunksByDocumentId(groupId, documentId);
        var result = new StringBuilder();
        int end = 0;
        for (var chunk : chunks) {
            String text = chunk.getChunkText();
            Integer start = chunk.getCharStart();
            Integer stop = chunk.getCharEnd();
            if (chunk.getMetadataJson() == null || !chunk.getMetadataJson().contains("\"blockIndex\"")
                    || text == null || start == null || stop == null || stop < start || start < 0) return "";
            if (stop <= end) continue;
            int prefix = text.length() - (stop - Math.max(start, end));
            if (prefix < 0) return "";
            if (!result.isEmpty() && start > end) result.append('\n');
            result.append(text, prefix, text.length());
            end = stop;
        }
        return result.toString();
    }

    /** 解析存储桶名称（优先使用文档实体上指定的桶，否则回退到默认桶）。 */
    private String resolveBucket(DocumentEntity document) {
        if (document.getStorageBucket() != null && !document.getStorageBucket().isBlank()) {
            return document.getStorageBucket();
        }
        return storageService.getDefaultBucket();
    }

    private DocumentEntity loadDocument(Long documentId, Long groupId) {
        if (documentId == null || documentId <= 0) {
            throw new BusinessException("文档ID非法");
        }
        DocumentEntity document = documentMapper.selectByIdAndGroupId(documentId, groupId);
        if (document == null) {
            throw new BusinessException("文档不存在或已删除");
        }
        if (!DocumentStatus.READY.name().equals(document.getStatus())) {
            throw new BusinessException("文档尚未就绪，暂不可预览");
        }
        return document;
    }

    private void requireGroupId(Long groupId) {
        if (groupId == null || groupId <= 0) {
            throw new BusinessException("groupId 非法");
        }
    }
}
