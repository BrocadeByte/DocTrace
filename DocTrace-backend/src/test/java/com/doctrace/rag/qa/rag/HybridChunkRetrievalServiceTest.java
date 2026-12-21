package com.doctrace.rag.qa.rag;

import com.doctrace.rag.document.mapper.DocumentMapper;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.qa.config.QueryPlanningConfiguration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.doctrace.rag.engine.elasticsearch.ElasticsearchChunkIndexService;
import com.doctrace.rag.engine.pgvector.PgVectorRetrievalAdapter;
import com.doctrace.rag.ingestion.mapper.DocumentChunkMapper;
import com.doctrace.rag.ingestion.model.entity.DocumentChunkEntity;
import com.doctrace.rag.qa.model.QueryPlanResult;
import com.doctrace.rag.qa.model.QueryPlanStrategy;
import com.doctrace.rag.qa.service.QueryPlanningService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
@DisplayName("混合切片检索服务")
class HybridChunkRetrievalServiceTest {

    private final RetrievalChannels channels = new RetrievalChannels(8, 16, 5000, 3000, 6000, true);

    @org.junit.jupiter.api.AfterEach
    void shutdown() {
        channels.close();
    }

    @Mock
    private PgVectorRetrievalAdapter vectorRetrievalAdapter;

    @Mock
    private ElasticsearchChunkIndexService elasticsearchChunkIndexService;

    @Mock
    private DocumentChunkMapper documentChunkMapper;

    @Mock
    private QueryPlanningService queryPlanningService;

    @Mock
    private DocumentMapper documentMapper;

    private HybridChunkRetrievalService service() {
        return new HybridChunkRetrievalService(vectorRetrievalAdapter, elasticsearchChunkIndexService,
                documentChunkMapper, queryPlanningService, documentMapper, channels, 0);
    }

    @Test
    @DisplayName("空库在查询规划前直接结束，不调用任何外部服务")
    void emptyKnowledgeBase() {
        var result = service().retrieve(1L, "汽车大灯修复", 5);
        assertThat(result.status()).isEqualTo(RetrievalStatus.EMPTY_KNOWLEDGE_BASE);
        assertThat(result.documents()).isEmpty();
        verifyNoInteractions(queryPlanningService, vectorRetrievalAdapter, elasticsearchChunkIndexService,
                documentChunkMapper);
    }

    @Test
    @DisplayName("查询模板保留 JSON 示例和原始问题")
    void rendersPlanningExamples() {
        String question = "如何修复 {车灯} <组件>？";
        String prompt = new QueryPlanningConfiguration().queryPlanningUserPromptTemplate()
                .render(Map.of("question", question));
        assertThat(prompt).contains("\"strategy\": \"REWRITE\"", question).doesNotContain("<question>");
    }

    @ParameterizedTest(name = "向量失败={0}，关键词失败={1}，有命中={2}，预期状态={3}")
    @CsvSource({
            "false,false,false,NO_MATCH,NONE",
            "true,false,false,PARTIAL_NO_MATCH,NONE",
            "false,true,false,PARTIAL_NO_MATCH,NONE",
            "true,true,false,RETRIEVAL_FAILED,NONE",
            "true,false,true,PARTIAL_SUCCESS,KEYWORD",
            "false,true,true,PARTIAL_SUCCESS,VECTOR",
            "false,false,true,SUCCESS,BOTH"
    })
    void degradesIndependently(boolean vectorFails, boolean keywordFails, boolean found,
                              RetrievalStatus status, String source) {
        when(documentMapper.existsReadyDocument(1L)).thenReturn(true);
        when(queryPlanningService.plan("问")).thenReturn(new QueryPlanResult(QueryPlanStrategy.DIRECT, List.of("问")));
        when(vectorRetrievalAdapter.search(1L, "问", 50)).thenAnswer(call -> {
            if (vectorFails) throw new BusinessException("HTTP 401 invalid_api_key");
            return found ? List.of(new PgVectorRetrievalAdapter.VectorHit(10L, 101L, 0, "内容", 0.98)) : List.of();
        });
        when(elasticsearchChunkIndexService.search(1L, "问", 50)).thenAnswer(call -> {
            if (keywordFails) throw new BusinessException("ES 不可用");
            return found ? List.of(new ElasticsearchChunkIndexService.KeywordHit(
                    10L, 101L, 0, "doc1.md", "内容", 8.0, 0.8)) : List.of();
        });
        if (found) {
            when(documentChunkMapper.selectQaReadyChunksByIds(eq(1L), anyList())).thenReturn(List.of(readyRow(101L)));
            when(documentChunkMapper.selectReadyActiveChunksByDocumentId(1L, 10L))
                    .thenReturn(List.of(chunk(101L, 10L, 0, "内容")));
        }
        var result = service().retrieve(1L, "问", 5);
        assertThat(result.status()).isEqualTo(status);
        if (found) {
            assertThat(result.documents()).singleElement()
                    .satisfies(doc -> assertThat(doc.getMetadata()).containsEntry("retrievalSource", source));
        } else {
            assertThat(result.documents()).isEmpty();
            verifyNoInteractions(documentChunkMapper);
        }
    }

    @Test
    @DisplayName("首个子查询的密钥无效时，后续只执行关键词检索")
    void skipsSubsequentUnauthorizedEmbeddings() {
        when(documentMapper.existsReadyDocument(1L)).thenReturn(true);
        when(queryPlanningService.plan("问")).thenReturn(
                new QueryPlanResult(QueryPlanStrategy.DECOMPOSE, List.of("甲", "乙")));
        when(vectorRetrievalAdapter.search(1L, "甲", 50))
                .thenThrow(new BusinessException("向量化失败", new RuntimeException("HTTP 401 invalid_api_key")));
        assertThat(service().retrieve(1L, "问", 5).status()).isEqualTo(RetrievalStatus.PARTIAL_NO_MATCH);
        verify(vectorRetrievalAdapter, never()).search(1L, "乙", 50);
        verify(elasticsearchChunkIndexService).search(1L, "乙", 50);
    }

    @Test
    @DisplayName("按每个文档总结时应优先覆盖不同文档")
    void shouldPreferDifferentDocumentsWhenQuestionAsksEachDocumentSummary() {
        String question = "请根据团队所有文档，总结每个文档的知识要点";
        HybridChunkRetrievalService service = new HybridChunkRetrievalService(
                vectorRetrievalAdapter,
                elasticsearchChunkIndexService,
                documentChunkMapper,
                queryPlanningService,
                documentMapper, channels,
                0
        );

        when(documentMapper.existsReadyDocument(1L)).thenReturn(true);
        when(queryPlanningService.plan(question))
                .thenReturn(new QueryPlanResult(QueryPlanStrategy.DIRECT, List.of(question)));
        when(vectorRetrievalAdapter.search(eq(1L), eq(question), anyInt()))
                .thenReturn(List.of(
                        new PgVectorRetrievalAdapter.VectorHit(10L, 101L, 0, "doc1 chunk0", 0.99D),
                        new PgVectorRetrievalAdapter.VectorHit(10L, 102L, 1, "doc1 chunk1", 0.98D),
                        new PgVectorRetrievalAdapter.VectorHit(10L, 103L, 2, "doc1 chunk2", 0.97D),
                        new PgVectorRetrievalAdapter.VectorHit(20L, 201L, 0, "doc2 chunk0", 0.96D),
                        new PgVectorRetrievalAdapter.VectorHit(30L, 301L, 0, "doc3 chunk0", 0.95D)
                ));
        when(elasticsearchChunkIndexService.search(eq(1L), eq(question), anyInt()))
                .thenReturn(List.of());
        when(documentChunkMapper.selectQaReadyChunksByIds(eq(1L), anyList()))
                .thenAnswer(invocation -> invocation.<List<Long>>getArgument(1).stream()
                        .map(this::readyRow)
                        .toList());
        when(documentChunkMapper.selectReadyActiveChunksByDocumentId(eq(1L), eq(10L)))
                .thenReturn(List.of(
                        chunk(101L, 10L, 0, "doc1 chunk0"),
                        chunk(102L, 10L, 1, "doc1 chunk1"),
                        chunk(103L, 10L, 2, "doc1 chunk2")
                ));
        when(documentChunkMapper.selectReadyActiveChunksByDocumentId(eq(1L), eq(20L)))
                .thenReturn(List.of(chunk(201L, 20L, 0, "doc2 chunk0")));
        when(documentChunkMapper.selectReadyActiveChunksByDocumentId(eq(1L), eq(30L)))
                .thenReturn(List.of(chunk(301L, 30L, 0, "doc3 chunk0")));

        RetrievedEvidenceBundle bundle = service.retrieve(1L, question, 3);

        List<Object> documentIds = bundle.documents().stream()
                .map(Document::getMetadata)
                .map(metadata -> metadata.get("documentId"))
                .toList();
        assertThat(documentIds).containsExactly(10L, 20L, 30L);
    }

    private Map<String, Object> readyRow(Long chunkId, Long documentId, Integer chunkIndex, String fileName) {
        return Map.of(
                "groupId", 1L,
                "chunkId", chunkId,
                "documentId", documentId,
                "chunkIndex", chunkIndex,
                "chunkText", fileName + " text",
                "fileName", fileName
        );
    }

    private Map<String, Object> readyRow(Long chunkId) {
        return switch (chunkId.intValue()) {
            case 101 -> readyRow(101L, 10L, 0, "doc1.md");
            case 102 -> readyRow(102L, 10L, 1, "doc1.md");
            case 103 -> readyRow(103L, 10L, 2, "doc1.md");
            case 201 -> readyRow(201L, 20L, 0, "doc2.md");
            case 301 -> readyRow(301L, 30L, 0, "doc3.md");
            default -> throw new IllegalArgumentException("Unexpected chunkId: " + chunkId);
        };
    }

    private DocumentChunkEntity chunk(Long chunkId, Long documentId, Integer chunkIndex, String text) {
        DocumentChunkEntity entity = new DocumentChunkEntity();
        entity.setId(chunkId);
        entity.setGroupId(1L);
        entity.setDocumentId(documentId);
        entity.setChunkIndex(chunkIndex);
        entity.setChunkText(text);
        return entity;
    }

    @Test
    @DisplayName("GLOBAL策略时应当遍历全部READY状态文档的首个切片")
    void shouldTraverseAllReadyDocumentsWhenStrategyIsGlobal() {
        String question = "知识库里有些什么文档，总结大纲";
        HybridChunkRetrievalService service = new HybridChunkRetrievalService(
                vectorRetrievalAdapter,
                elasticsearchChunkIndexService,
                documentChunkMapper,
                queryPlanningService,
                documentMapper, channels,
                0
        );

        when(documentMapper.existsReadyDocument(1L)).thenReturn(true);
        when(queryPlanningService.plan(question))
                .thenReturn(new QueryPlanResult(QueryPlanStrategy.GLOBAL, List.of(question)));

        com.doctrace.rag.document.model.entity.DocumentEntity doc1 = new com.doctrace.rag.document.model.entity.DocumentEntity();
        doc1.setId(10L);
        doc1.setGroupId(1L);
        doc1.setFileName("doc1.txt");
        doc1.setStatus("READY");
        doc1.setDeleted(false);

        com.doctrace.rag.document.model.entity.DocumentEntity doc2 = new com.doctrace.rag.document.model.entity.DocumentEntity();
        doc2.setId(20L);
        doc2.setGroupId(1L);
        doc2.setFileName("doc2.txt");
        doc2.setStatus("READY");
        doc2.setDeleted(false);

        when(documentMapper.selectList(org.mockito.ArgumentMatchers.any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class)))
                .thenReturn(List.of(doc1, doc2));

        when(documentChunkMapper.selectReadyActiveChunksByDocumentId(1L, 10L))
                .thenReturn(List.of(
                        chunk(101L, 10L, 0, "doc1 chunk0 text"),
                        chunk(102L, 10L, 1, "doc1 chunk1 text")
                ));

        when(documentChunkMapper.selectReadyActiveChunksByDocumentId(1L, 20L))
                .thenReturn(List.of(
                        chunk(201L, 20L, 0, "doc2 chunk0 text")
                ));

        RetrievedEvidenceBundle bundle = service.retrieve(1L, question, 5);

        assertThat(bundle.documents()).hasSize(2);
        assertThat(bundle.documents().get(0).getText()).contains("doc1 chunk0 text");
        assertThat(bundle.documents().get(1).getText()).contains("doc2 chunk0 text");
        assertThat(bundle.documents().get(0).getMetadata().get("documentId")).isEqualTo(10L);
        assertThat(bundle.documents().get(0).getMetadata().get("chunkIndex")).isEqualTo(0);
        assertThat(bundle.documents().get(0).getMetadata().get("retrievalSource")).isEqualTo("GLOBAL");
        assertThat(bundle.evidenceLevel()).isEqualTo(com.doctrace.rag.qa.model.EvidenceLevel.SUFFICIENT);
    }
}
