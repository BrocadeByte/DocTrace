package com.doctrace.rag.assistant.agent;

import com.doctrace.rag.assistant.model.vo.tool.KnowledgeBaseSearchToolResponse;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.qa.model.vo.AskQuestionResponse.Citation;
import com.doctrace.rag.qa.rag.RetrievalStatus;
import com.doctrace.rag.qa.service.QaRetrievalService;
import lombok.extern.slf4j.Slf4j;
import com.doctrace.rag.qa.service.QaRetrievalService.QaRetrievalResult;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 知识库检索工具。
 * <p>作为 Spring AI Tool 暴露给 Agent，用于在 KB_SEARCH 模式下执行知识库检索。</p>
 * <p>工具名称：{@value #TOOL_NAME}，功能：根据用户查询检索知识库组中的相关文档片段。</p>
 */
@Slf4j
@Component
public class AssistantKnowledgeBaseTool {

    public static final String TOOL_NAME = "knowledgeBaseSearch";
    public static final String GROUP_ID_CONTEXT_KEY = "groupId";
    public static final String RESULT_HOLDER_CONTEXT_KEY = "knowledgeBaseToolResultHolder";
    private static final int SNIPPET_LIMIT = 400;

    private final QaRetrievalService qaRetrievalService;

    public AssistantKnowledgeBaseTool(QaRetrievalService qaRetrievalService) {
        this.qaRetrievalService = qaRetrievalService;
    }

    /**
     * 执行知识库检索。
     * <p>作为 Spring AI Tool 暴露给 ReactAgent，Agent 会在需要检索外部知识时自动调用。
     * 每轮只执行一次检索，重复请求保留首次检索结果，下一轮可以继续检索。</p>
     * <p>检索结果通过 {@link AssistantKnowledgeBaseToolResultHolder} 记录引用列表，
     * 供 {@link AssistantAgentFacade} 在构建最终响应时使用。</p>
     *
     * @param query       用于检索知识库的查询文本，通常为用户的当前问题
     * @param toolContext Spring AI 工具上下文，包含 groupId 和结果持有器
     * @return 知识库检索结果，包含成功标识、证据列表和引用列表
     */
    @Tool(
            name = TOOL_NAME,
            description = "在当前已选择的知识库组内检索相关证据片段。只返回证据，不生成最终答案。"
    )
    public KnowledgeBaseSearchToolResponse search(
            @ToolParam(description = "用于检索知识库的查询文本，通常使用用户当前问题。") String query,
            ToolContext toolContext
    ) {
        Long groupId = readGroupId(toolContext);
        AssistantKnowledgeBaseToolResultHolder resultHolder = readResultHolder(toolContext);
        if (!resultHolder.tryStart()) {
            return stopped("DUPLICATE_TOOL_CALL", "本轮已请求过知识库检索，请停止调用工具。");
        }
        try {
            var result = qaRetrievalService.retrieveEvidence(groupId, requireQuery(query));
            var response = toResponse(result);
            // 摘录仅用于展示和历史回看，避免向模型重复发送已有的证据正文。
            resultHolder.complete(result.bundle().status(), snapshotCitations(response));
            return response;
        } catch (RuntimeException ex) {
            // 框架可能把工具异常写入模型上下文，在这里截断，不回传服务商报错或密钥。
            resultHolder.fail(ex);
            log.warn("知识库工具执行异常 groupId={} type={}", groupId, ex.getClass().getSimpleName());
            return stopped(RetrievalStatus.RETRIEVAL_FAILED.name(), RetrievalStatus.RETRIEVAL_FAILED.message());
        }
    }

    private List<Citation> snapshotCitations(KnowledgeBaseSearchToolResponse response) {
        var byChunk = new HashMap<Long, KnowledgeBaseSearchToolResponse.Evidence>();
        for (var evidence : response.evidences()) {
            if (evidence.chunkId() != null) byChunk.putIfAbsent(evidence.chunkId(), evidence);
        }
        return response.citations().stream().map(citation -> {
            var evidence = byChunk.get(citation.chunkId());
            if (evidence == null || !Objects.equals(citation.documentId(), evidence.documentId())
                    || !StringUtils.hasText(evidence.snippet())) {
                return citation;
            }
            String text = evidence.snippet().strip();
            String header = "文件名：" + evidence.fileName() + "\n";
            if (text.startsWith(header)) text = text.substring(header.length()).strip();
            if (text.codePointCount(0, text.length()) > SNIPPET_LIMIT) {
                text = text.substring(0, text.offsetByCodePoints(0, SNIPPET_LIMIT - 1)) + "…";
            }
            return new Citation(citation.documentId(), citation.chunkId(), citation.chunkIndex(),
                    citation.fileName(), citation.score(), text);
        }).toList();
    }

    private KnowledgeBaseSearchToolResponse stopped(String code, String message) {
        return new KnowledgeBaseSearchToolResponse(false, code, message, null, message, List.of(), List.of());
    }

    private KnowledgeBaseSearchToolResponse toResponse(QaRetrievalResult result) {
        List<Document> documents = result.bundle().documents();
        if (documents.isEmpty()) {
            var status = result.bundle().status();
            return stopped(status.name(), status.message());
        }
        return new KnowledgeBaseSearchToolResponse(
                true,
                null,
                null,
                result.bundle().evidenceLevel() == null ? null : result.bundle().evidenceLevel().name(),
                result.bundle().evidenceGuidance(),
                documents.stream().map(this::toEvidence).toList(),
                result.citations()
        );
    }

    private String requireQuery(String query) {
        if (!StringUtils.hasText(query)) {
            throw new BusinessException("知识库检索 query 不能为空");
        }
        return query.trim();
    }

    private Long readGroupId(ToolContext toolContext) {
        if (toolContext == null || toolContext.getContext() == null) {
            throw new BusinessException("知识库检索缺少工具上下文");
        }
        Object value = toolContext.getContext().get(GROUP_ID_CONTEXT_KEY);
        if (value instanceof Number number && number.longValue() > 0) {
            return number.longValue();
        }
        if (value instanceof String stringValue && StringUtils.hasText(stringValue)) {
            try {
                long parsed = Long.parseLong(stringValue);
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        throw new BusinessException("知识库检索缺少 groupId");
    }

    private AssistantKnowledgeBaseToolResultHolder readResultHolder(ToolContext toolContext) {
        Object value = toolContext.getContext().get(RESULT_HOLDER_CONTEXT_KEY);
        if (value instanceof AssistantKnowledgeBaseToolResultHolder holder) {
            return holder;
        }
        throw new BusinessException("知识库检索缺少结果上下文");
    }

    private KnowledgeBaseSearchToolResponse.Evidence toEvidence(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        return new KnowledgeBaseSearchToolResponse.Evidence(
                readLong(metadata, "documentId"),
                readLong(metadata, "chunkId"),
                readInteger(metadata, "chunkIndex"),
                readText(metadata, "fileName"),
                readScore(metadata),
                document.getText()
        );
    }

    private Long readLong(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        return value instanceof Number number ? number.longValue() : null;
    }

    private Integer readInteger(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        return value instanceof Number number ? number.intValue() : null;
    }

    private double readScore(Map<String, Object> metadata) {
        Object value = metadata.get("score");
        return value instanceof Number number ? number.doubleValue() : 0D;
    }

    private String readText(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        return value instanceof String text ? text : null;
    }
}
