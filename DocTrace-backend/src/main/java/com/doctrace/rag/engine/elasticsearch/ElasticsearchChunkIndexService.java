package com.doctrace.rag.engine.elasticsearch;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.common.exception.ForbiddenException;
import com.doctrace.rag.ingestion.model.entity.DocumentChunkEntity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.EOFException;
import java.io.IOException;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Elasticsearch 文档切片索引服务，兼具 <b>索引管理</b> 和 <b>关键词检索</b> 两大职责。
 * <p>
 * <b>职责一：索引管理（写入）</b>
 * <ul>
 *   <li>将文档切片写入 ES 索引（{@link #indexReadyChunks}）</li>
 *   <li>按 documentId 批量删除过期索引（{@link #deleteDocumentChunks}）</li>
 *   <li>写入前检测并创建索引（{@link #ensureIndexInitialized}）</li>
 * </ul>
 * <p>
 * <b>职责二：关键词检索（召回）</b>
 * <ul>
 *   <li>基于 IK 中文分词的全文本检索（{@link #search}）</li>
 *   <li>双层打分：bool 初排 + rescore 二次精排</li>
 *   <li>多字段加权：fileName 和 chunkText 各有 match_phrase / match 两种匹配策略</li>
 *   <li>分数归一化：将对数变换后的原始分数压缩到 [0, 1] 区间</li>
 * </ul>
 * <p>
 * <b>检索安全保障：</b>
 * <ul>
 *   <li>filter 层强制过滤 groupId + status=READY + deleted=false</li>
 *   <li>仅无命中返回空列表，通道故障向上抛出，由混合检索服务决定是否降级</li>
 * </ul>
 * <p>
 * <b>通信方式：</b>通过 JDK 原生 {@link HttpClient} 直接调用 ES REST API，
 * 无第三方 ES 客户端依赖。
 *
 * @author DocTrace-RAG Team
 * @see KeywordHit 关键词检索命中结果记录
 */
@Service
@Slf4j
public class ElasticsearchChunkIndexService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration WRITE_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration CREATE_TIMEOUT = Duration.ofSeconds(60);
    private static final int BULK_SIZE = 200;

    // 仅索引维护使用重试，在线检索仍按原来的时限降级。
    private final RetryTemplate writeRetry = RetryTemplate.builder()
            .maxAttempts(3)
            .exponentialBackoff(2000, 2, 4000)
            .retryOn(TransientEsException.class)
            .build();

    /** 关键词分数归一化的参考基准值，用于对数变换 */
    private static final double KEYWORD_SCORE_REFERENCE = 100D;

    /** ES 索引中文档切片的有效状态标识 */
    private static final String READY_STATUS = "READY";

    /** JSON 序列化 / 反序列化工具 */
    private final ObjectMapper objectMapper;

    /** JDK 原生 HTTP 客户端，复用连接池 */
    private final HttpClient httpClient;

    /** ES 基础 URL（scheme + host + port），如 {@code http://localhost:9200} */
    private final String baseUrl;

    /** ES 索引名称 */
    private final String indexName;

    /** 索引是否已初始化（volatile 保证多线程可见性） */
    private volatile boolean indexInitialized;

    /**
     * Spring 构造注入，通过 {@code @Value} 读取 ES 连接配置。
     *
     * @param objectMapper Jackson ObjectMapper
     * @param host         ES 主机地址，默认 {@code localhost}
     * @param port         ES 端口，默认 {@code 9200}
     * @param scheme       ES 协议，默认 {@code http}
     * @param indexName    ES 索引名称，默认 {@code argus_rag_document_chunks}
     */
    @Autowired
    public ElasticsearchChunkIndexService(
            ObjectMapper objectMapper,
            @Value("${elasticsearch.host:localhost}") String host,
            @Value("${elasticsearch.port:9200}") int port,
            @Value("${elasticsearch.scheme:http}") String scheme,
            @Value("${elasticsearch.index-name:argus_rag_document_chunks}") String indexName
    ) {
        this(
                objectMapper,
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(),
                host,
                port,
                scheme,
                indexName
        );
    }

    /**
     * 包私有构造器，用于测试时注入 mock {@link HttpClient}。
     *
     * @param objectMapper Jackson ObjectMapper
     * @param httpClient   JDK HTTP 客户端实例
     * @param host         ES 主机
     * @param port         ES 端口
     * @param scheme       ES 协议
     * @param indexName    ES 索引名称
     */
    ElasticsearchChunkIndexService(
            ObjectMapper objectMapper,
            HttpClient httpClient,
            String host,
            int port,
            String scheme,
            String indexName
    ) {
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.baseUrl = "%s://%s:%d".formatted(scheme, host, port);
        this.indexName = indexName;
    }

    /**
     * 将一批文档切片写入 ES 索引，用于后续关键词检索。
     * 每批独立重试。收到逐项响应时，只重发临时失败的切片。
     */
    public void indexReadyChunks(String fileName, List<DocumentChunkEntity> chunks) {
        if (!StringUtils.hasText(fileName) || chunks == null || chunks.isEmpty()) {
            throw new BusinessException("ES 索引写入缺少文件名或切片");
        }
        chunks.forEach(this::validateChunk);
        ensureIndexInitialized();
        for (int offset = 0; offset < chunks.size(); offset += BULK_SIZE) {
            var pending = new ArrayList<>(chunks.subList(offset, Math.min(offset + BULK_SIZE, chunks.size())));
            writeRetry.execute(context -> {
                indexBatch(fileName, pending);
                return null;
            });
        }
    }

    /**
     * 按文档 ID 批量删除该文档在 ES 中的所有切片索引。
     * <p>
     * 使用 ES 的 {@code _delete_by_query} API，条件为 {@code term: {documentId: xxx}}。
     * 索引不存在时直接返回，其他失败交给调用方处理。
     *
     * @param documentId 要清理的文档 ID
     */
    public void deleteDocumentChunks(Long documentId) {
        if (documentId == null || documentId <= 0) {
            return;
        }
        // 首次上传时没有旧索引可清理，404 可直接跳过。
        String path = "/%s/_delete_by_query".formatted(indexName);
        Map<String, Object> requestBody = Map.of("query", Map.of("term", Map.of("documentId", documentId)));
        writeRetry.execute(context -> {
            var response = send("POST", path, json(requestBody), WRITE_TIMEOUT);
            if (response.statusCode() == 404) {
                indexInitialized = false;
                return null;
            }
            JsonNode result = parseResponse(response);
            if (result.path("timed_out").asBoolean()) {
                throw new TransientEsException("ES 索引清理超时", null);
            }
            if (!result.path("failures").isEmpty()) {
                throw new BusinessException("ES 索引清理未完成");
            }
            log.info("ES 文档切片索引删除完成: documentId={}", documentId);
            return null;
        });
    }

    /**
     * 执行 ES 关键词全文检索，返回与问题最匹配的 topK 个文档切片。
     * <p>
     * <b>检索策略：</b>
     * <ol>
     *   <li><b>Filter 过滤层：</b>限定 groupId + status=READY + deleted=false</li>
     *   <li><b>Should 召回层：</b>同时对 fileName 和 chunkText 做
     *       match_phrase（短语匹配，boost 6~8）和 match（分词匹配，boost 3~4）</li>
     *   <li><b>Rescore 精排层：</b>用更严格的 operator=and 算子做二次打分，
     *       修正初排的位置偏差</li>
     *   <li><b>分数归一化：</b>通过 {@link #normalizeKeywordScore} 将对数变换后的分数
     *       压缩到 [0, 1] 区间</li>
     * </ol>
     * <p>
     * 检索异常交给混合检索层判定降级，空列表仅表示无命中。
     *
     * @param groupId  群组 ID
     * @param question 检索关键词 / 问题文本
     * @param topK     返回的最大结果数
     * @return 关键词匹配的切片列表（含归一化分数），无结果时返回空列表
     */
    public List<KeywordHit> search(Long groupId, String question, int topK) {
        if (groupId == null || groupId <= 0 || !StringUtils.hasText(question) || topK <= 0) {
            return List.of();
        }
        // 查询只读，索引缺失应触发降级，不能临时创建空索引后误报无命中。
        long startNano = System.nanoTime();
        Map<String, Object> requestBody = buildKeywordSearchRequestBody(groupId, question, topK);
        JsonNode root = parseResponse(send("POST", "/" + indexName + "/_search", json(requestBody), READ_TIMEOUT));
        JsonNode hitsNode = root.path("hits").path("hits");
        if (root.path("timed_out").asBoolean()) {
            throw new BusinessException("ES 关键词检索超时", new HttpTimeoutException("ES 查询超时"));
        }
        if (!hitsNode.isArray() || root.path("_shards").path("failed").asInt() > 0) {
            throw new BusinessException("ES 关键词检索响应不完整");
        }
        if (hitsNode.isEmpty()) {
            long elapsedMs = (System.nanoTime() - startNano) / 1_000_000;
            log.info("关键词检索完成: groupId={}, topK={}, hitCount=0, elapsedMs={}", groupId, topK, elapsedMs);
            return List.of();
        }
        List<KeywordHit> hits = new ArrayList<>();
        for (JsonNode hitNode : hitsNode) {
            JsonNode sourceNode = hitNode.path("_source");
            if (sourceNode.path("groupId").asLong(-1) != groupId) {
                throw new ForbiddenException("关键词检索返回了跨群组数据");
            }
            double rawScore = hitNode.path("_score").asDouble(0D);
            hits.add(new KeywordHit(
                    sourceNode.path("documentId").asLong(),
                    sourceNode.path("chunkId").asLong(),
                    sourceNode.path("chunkIndex").asInt(),
                    sourceNode.path("fileName").asText(""),
                    sourceNode.path("chunkText").asText(""),
                    rawScore,
                    normalizeKeywordScore(rawScore)
            ));
        }
        long elapsedMs = (System.nanoTime() - startNano) / 1_000_000;
        log.info("关键词检索完成: groupId={}, topK={}, hitCount={}, elapsedMs={}",
                groupId, topK, hits.size(), elapsedMs);
        return List.copyOf(hits);
    }

    private void indexBatch(String fileName, List<DocumentChunkEntity> pending) {
        StringBuilder body = new StringBuilder();
        for (var chunk : pending) {
            // 网络超时无法判断服务端是否已写入，使用固定 _id 幂等覆盖。
            body.append(json(Map.of("index", Map.of("_id", chunk.getId().toString())))).append('\n');
            body.append(json(Map.of(
                    "chunkId", chunk.getId(), "groupId", chunk.getGroupId(),
                    "documentId", chunk.getDocumentId(), "chunkIndex", chunk.getChunkIndex(),
                    "fileName", fileName, "chunkText", chunk.getChunkText(),
                    "status", READY_STATUS, "deleted", false))).append('\n');
        }
        JsonNode result = parseResponse(send("POST", "/" + indexName + "/_bulk", body.toString(), WRITE_TIMEOUT));
        JsonNode items = result.path("items");
        if (!items.isArray() || items.size() != pending.size()) {
            throw new BusinessException("ES 批量写入响应不完整");
        }
        List<DocumentChunkEntity> failed = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i).path("index");
            int status = item.path("status").asInt();
            if (isTransient(status)) {
                failed.add(pending.get(i));
            } else if (status < 200 || status >= 300 || item.hasNonNull("error")) {
                throw new BusinessException("ES 切片写入失败，chunkId=" + pending.get(i).getId() + "，状态码=" + status);
            }
        }
        if (!failed.isEmpty()) {
            pending.clear();
            pending.addAll(failed);
            throw new TransientEsException("ES 暂时无法写入 " + failed.size() + " 个切片", null);
        }
        if (result.path("errors").asBoolean()) {
            throw new BusinessException("ES 批量写入结果异常");
        }
    }

    /**
     * 校验文档切片的必要字段是否完整。
     * <p>
     * 检查项：chunk 非 null、id/groupId/documentId/chunkIndex 非 null、chunkText 非空。
     *
     * @param chunk 文档切片实体
     * @throws BusinessException 任一必要字段缺失时抛出
     */
    private void validateChunk(DocumentChunkEntity chunk) {
        if (chunk == null
                || chunk.getId() == null
                || chunk.getGroupId() == null
                || chunk.getDocumentId() == null
                || chunk.getChunkIndex() == null
                || !StringUtils.hasText(chunk.getChunkText())) {
            throw new BusinessException("ES 索引写入缺少必要 chunk 字段");
        }
    }

    /** 重试前先检查索引，上次超时的创建请求可能已在服务端成功。 */
    private synchronized void ensureIndexInitialized() {
        if (indexInitialized) {
            return;
        }
        writeRetry.execute(context -> {
            String path = "/" + indexName;
            var check = send("HEAD", path, null, READ_TIMEOUT);
            if (check.statusCode() == 404) {
                var created = send("PUT", path, json(buildCreateIndexRequestBody()), CREATE_TIMEOUT);
                boolean alreadyExists = created.statusCode() == 400 && "resource_already_exists_exception".equals(
                        readJson(created.body()).path("error").path("type").asText());
                if (!alreadyExists) {
                    JsonNode result = parseResponse(created);
                    if (!result.path("shards_acknowledged").asBoolean(true)) {
                        throw new BusinessException("ES 索引主分片尚未就绪，请检查磁盘空间和分片状态后重试");
                    }
                }
                log.info("ES 索引初始化完成: {}", indexName);
            } else {
                checkStatus(check.statusCode());
            }
            return null;
        });
        indexInitialized = true;
    }

    /**
     * 构建 ES 索引创建请求体（settings + mappings）。
     * <p>
     * <b>Analysis 配置：</b>
     * <ul>
     *   <li>{@code argus_rag_ik_index} —— 索引端使用 IK 最大切分（ik_max_word），提高召回覆盖率</li>
     *   <li>{@code argus_rag_ik_search} —— 查询端使用 IK 智能切分（ik_smart），提高精确度</li>
     * </ul>
     * <p>
     * <b>Mappings 字段：</b>
     * <ul>
     *   <li>{@code groupId / documentId / chunkId} —— long 类型（精确匹配 + filter）</li>
     *   <li>{@code chunkIndex} —— integer 类型</li>
     *   <li>{@code status} —— keyword 类型（精确 term 过滤）</li>
     *   <li>{@code deleted} —— boolean 类型</li>
     *   <li>{@code fileName} —— text 类型，双字段（原字段 + keyword 子字段）</li>
     *   <li>{@code chunkText} —— text 类型，IK 中文分词</li>
     * </ul>
     * <p>
     * <b>可见性：</b>包私有，供单元测试验证索引定义。
     *
     * @return ES 索引创建请求体 Map
     */
    Map<String, Object> buildCreateIndexRequestBody() {
        return Map.of(
                "settings", Map.of(
                        "analysis", Map.of(
                                "analyzer", Map.of(
                                        "argus_rag_ik_index", Map.of(
                                                "type", "custom",
                                                "tokenizer", "ik_max_word"
                                        ),
                                        "argus_rag_ik_search", Map.of(
                                                "type", "custom",
                                                "tokenizer", "ik_smart"
                                        )
                                )
                        )
                ),
                "mappings", Map.of(
                        "properties", Map.of(
                                "groupId", Map.of("type", "long"),
                                "documentId", Map.of("type", "long"),
                                "chunkId", Map.of("type", "long"),
                                "chunkIndex", Map.of("type", "integer"),
                                "status", Map.of("type", "keyword"),
                                "deleted", Map.of("type", "boolean"),
                                "fileName", Map.of(
                                        "type", "text",
                                        "analyzer", "argus_rag_ik_index",
                                        "search_analyzer", "argus_rag_ik_search",
                                        "fields", Map.of(
                                                "keyword", Map.of(
                                                        "type", "keyword",
                                                        "ignore_above", 256
                                                )
                                        )
                                ),
                                "chunkText", Map.of(
                                        "type", "text",
                                        "analyzer", "argus_rag_ik_index",
                                        "search_analyzer", "argus_rag_ik_search"
                                )
                        )
                )
        );
    }

    /**
     * 构建 ES 关键词检索请求体（两阶段打分）。
     * <p>
     * <b>结构：</b>
     * <pre>
     * {
     *   "size": topK,
     *   "_source": ["groupId", "documentId", "chunkId", "chunkIndex", "fileName", "chunkText"],
     *   "query": { bool: { filter: [...], should: [...], minimum_should_match: 1 } },
     *   "rescore": { window_size: topK, query: { ... } }
     * }
     * </pre>
     * <p>
     * <b>可见性：</b>包私有，供单元测试验证检索 DSL。
     *
     * @param groupId  群组 ID
     * @param question 检索文本
     * @param topK     返回上限
     * @return ES 检索请求体 Map
     */
    Map<String, Object> buildKeywordSearchRequestBody(Long groupId, String question, int topK) {
        Map<String, Object> boolQuery = Map.of(
                "filter", List.of(
                        Map.of("term", Map.of("groupId", groupId)),
                        Map.of("term", Map.of("status", READY_STATUS)),
                        Map.of("term", Map.of("deleted", false))
                ),
                "should", buildKeywordShouldClauses(question),
                "minimum_should_match", 1
        );
        return Map.of(
                "size", topK,
                "_source", List.of("groupId", "documentId", "chunkId", "chunkIndex", "fileName", "chunkText"),
                "query", Map.of("bool", boolQuery),
                "rescore", Map.of(
                        "window_size", topK,
                        "query", Map.of(
                                "query_weight", 0.2D,
                                "rescore_query_weight", 1.0D,
                                "score_mode", "total",
                                "rescore_query", Map.of(
                                        "bool", Map.of(
                                                "should", buildKeywordRescoreShouldClauses(question),
                                                "minimum_should_match", 1
                                        )
                                )
                        )
                )
        );
    }

    /**
     * 构建 ES bool query 中 should 子句列表（初排阶段）。
     * <p>
     * 四个打分维度：
     * <ol>
     *   <li>fileName 短语匹配——boost 8（文档名精确命中权重最高）</li>
     *   <li>fileName 分词匹配——boost 4（文档名模糊命中）</li>
     *   <li>chunkText 短语匹配——boost 6（内容精确命中）</li>
     *   <li>chunkText 分词匹配——boost 3（内容模糊命中）</li>
     * </ol>
     *
     * @param question 检索关键词
     * @return should 子句列表
     */
    private List<Map<String, Object>> buildKeywordShouldClauses(String question) {
        return List.of(
                Map.of("match_phrase", Map.of("fileName", Map.of("query", question, "boost", 8))),
                Map.of("match", Map.of("fileName", Map.of("query", question, "boost", 4))),
                Map.of("match_phrase", Map.of("chunkText", Map.of("query", question, "boost", 6))),
                Map.of("match", Map.of("chunkText", Map.of("query", question, "boost", 3)))
        );
    }

    /**
     * 构建 ES rescore 阶段的 should 子句列表（精排阶段）。
     * <p>
     * 与初排 {@link #buildKeywordShouldClauses} 的区别：
     * match 子句使用 {@code operator=and} 更严格要求所有词都匹配，
     * 确保精排阶段返回的结果精确度更高。
     *
     * @param question 检索关键词
     * @return rescore should 子句列表
     */
    private List<Map<String, Object>> buildKeywordRescoreShouldClauses(String question) {
        return List.of(
                Map.of("match_phrase", Map.of("fileName", Map.of("query", question, "boost", 8))),
                Map.of("match", Map.of("fileName", Map.of("query", question, "operator", "and", "boost", 5))),
                Map.of("match_phrase", Map.of("chunkText", Map.of("query", question, "boost", 7))),
                Map.of("match", Map.of("chunkText", Map.of("query", question, "operator", "and", "boost", 4)))
        );
    }

    private HttpResponse<String> send(String method, String path, String body, Duration timeout) {
        String type = path.endsWith("/_bulk") ? "application/x-ndjson" : "application/json";
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header("Content-Type", type)
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new BusinessException("ES 请求被中断", exception);
        } catch (HttpTimeoutException | SocketException | EOFException exception) {
            throw new TransientEsException("ES 连接异常或请求超时", exception);
        } catch (IOException exception) {
            throw new BusinessException("ES 请求失败", exception);
        }
    }

    private static boolean isTransient(int status) {
        return status == 408 || status == 429 || status == 502 || status == 503 || status == 504;
    }

    private static void checkStatus(int status) {
        if (isTransient(status)) {
            throw new TransientEsException("HTTP " + status + " ES 服务暂时不可用", null);
        }
        if (status < 200 || status >= 300) {
            throw new BusinessException("HTTP " + status + " ES 请求失败");
        }
    }

    private JsonNode parseResponse(HttpResponse<String> response) {
        checkStatus(response.statusCode());
        return readJson(response.body());
    }

    private JsonNode readJson(String body) {
        try {
            return objectMapper.readTree(body);
        } catch (IOException exception) {
            throw new BusinessException("ES 响应解析失败", exception);
        }
    }

    private String json(Map<String, ?> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (IOException exception) {
            throw new BusinessException("ES 请求序列化失败", exception);
        }
    }

    private static class TransientEsException extends BusinessException {
        TransientEsException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * 将 ES 原始相关性分数归一化到 [0, 1] 区间。
     * <p>
     * 使用对数变换 {@code log1p(x)} 压缩分数范围，消除不同查询间分数不可比的问题。
     * 公式：{@code min(1.0, log1p(rawScore) / log1p(KEYWORD_SCORE_REFERENCE))}
     * <p>
     * 如 rawScore=100 时归一化分数约为 1.0，rawScore=10 时约为 0.5。
     *
     * @param rawScore ES 返回的原始 _score（非负）
     * @return 归一化后的分数 [0, 1]
     */
    private double normalizeKeywordScore(double rawScore) {
        if (rawScore <= 0D) {
            return 0D;
        }
        return Math.min(1D, Math.log1p(rawScore) / Math.log1p(KEYWORD_SCORE_REFERENCE));
    }

    /**
     * ES 关键词检索的命中结果记录。
     * <p>
     * 不可变 record，可安全用于下游排序、融合和 LLM 上下文组装。
     * <p>
     * {@code rawScore} 为 ES 返回的原始 BM25 分数（无上界），
     * {@code normalizedScore} 为经 {@link #normalizeKeywordScore} 归一化后的 [0, 1] 分数。
     *
     * @param documentId      所属文档 ID
     * @param chunkId         切片 ID
     * @param chunkIndex      切片序号（从 0 开始）
     * @param fileName        原始文件名
     * @param chunkText       切片文本内容
     * @param rawScore        ES 原始 BM25 分数
     * @param normalizedScore 归一化后的 [0, 1] 分数
     */
    public record KeywordHit(
            Long documentId,
            Long chunkId,
            Integer chunkIndex,
            String fileName,
            String chunkText,
            double rawScore,
            double normalizedScore
    ) {
    }
}
