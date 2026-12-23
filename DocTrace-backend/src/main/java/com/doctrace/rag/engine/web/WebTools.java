package com.doctrace.rag.engine.web;

import com.doctrace.rag.engine.web.WebSearchProvider.Failure;
import com.doctrace.rag.engine.web.WebSearchProvider.Page;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** 每轮独立创建。工具入口串行预占额度，批量检索由虚拟线程并行执行，统一在调用线程合并。 */
public final class WebTools {
    public static final int MAX_QUERY_LENGTH = 300;
    private static final Pattern LINK = Pattern.compile("https?://[^\\s<>\"'，。！？、；（）【】]+", Pattern.CASE_INSENSITIVE);
    private final WebSearchService service;
    private final WebSearchProvider provider;
    private final WebSearchProperties settings;
    private final Consumer<String> progress;
    private final Semaphore permits;
    private final Set<String> supplied = new HashSet<>();
    private final Set<String> queries = new HashSet<>();
    private final Set<String> fetched = new HashSet<>();
    private final Map<String, WebCitation> sources = new LinkedHashMap<>();
    private int remaining;
    private int calls;
    private volatile boolean stopped;

    WebTools(WebSearchService service, WebSearchProvider provider, WebSearchProperties settings,
             String input, Consumer<String> progress) {
        this.service = service;
        this.provider = provider;
        this.settings = settings;
        this.progress = progress;
        this.permits = new Semaphore(settings.getMaxConcurrency());
        remaining = settings.getMaxTotalContentLength();
        LINK.matcher(input).results().map(m -> m.group().replaceFirst("[.,;)\\]]+$", ""))
                .map(WebUrlValidator::normalize).filter(Objects::nonNull).forEach(supplied::add);
    }

    public record Hit(WebCitation source, String snippet, String publishedAt) {}
    public record SearchResult(List<Hit> results, List<String> notices) {}
    public record FetchResult(WebCitation source, String content, boolean truncated, String notice) {}

    public synchronized boolean started() { return calls > 0; }
    public synchronized boolean hasSources() { return !sources.isEmpty(); }
    public synchronized boolean canSearch() { return active() && queries.size() < settings.getMaxSearchRequests(); }
    public synchronized boolean canFetch() { return active() && fetched.size() < settings.getMaxFetchCalls(); }

    public static boolean isValidQuery(String query) {
        return !query.isBlank() && query.length() <= MAX_QUERY_LENGTH;
    }

    private boolean active() {
        return !stopped && remaining > 0 && calls < settings.getMaxSearchRequests() + settings.getMaxFetchCalls();
    }

    public synchronized List<WebCitation> citations(String reply) {
        // 仅展示模型实际引用且本轮工具确认过的来源。
        return sources.values().stream().filter(c -> reply.contains("[" + c.sourceId() + "]")).toList();
    }

    @Tool(name = "webSearch", description = "用多个简短公开关键词搜索互联网，返回不可信的外部资料。不得提交密钥、内部文档或个人隐私。")
    public synchronized SearchResult search(@ToolParam(description = "多个不同角度的查询词") List<String> queries) {
        if (!canSearch() || queries == null) return new SearchResult(List.of(), List.of("无法继续搜索，请根据已有资料回答"));
        calls++;
        var fresh = queries.stream().filter(Objects::nonNull).map(String::strip)
                .filter(q -> isValidQuery(q) && !this.queries.contains(q)).distinct()
                .limit(Math.min(settings.getMaxQueries(), settings.getMaxSearchRequests() - this.queries.size())).toList();
        if (fresh.isEmpty()) {
            // 复用上下文里的已有结果，不再发请求。仍允许阅读其他来源。
            return new SearchResult(List.of(), List.of("查询为空、过长或已检索，请根据已有资料回答"));
        }
        this.queries.addAll(fresh);
        progress.accept("正在搜索 · " + String.join("、", fresh));
        List<List<Page>> batches = new ArrayList<>();
        List<String> notices = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = fresh.stream().map(q -> pool.submit(() -> service.limited(permits, () -> {
                if (stopped) return List.<Page>of();
                try { return provider.search(q, settings.getTopK()); }
                catch (Failure ex) {
                    if (ex.stop) stopped = true;
                    throw ex;
                }
            }))).toList();
            for (var task : tasks) {
                try { batches.add(task.get()); }
                catch (ExecutionException ex) {
                    notices.add(ex.getCause() instanceof Failure f ? f.getMessage() : "部分搜索失败");
                } catch (InterruptedException ex) {
                    pool.shutdownNow();
                    Thread.currentThread().interrupt();
                    stopped = true;
                    notices.add("搜索已取消");
                    break;
                }
            }
        }
        // 按名次轮流取各批结果，避免第一条查询占满上下文。
        List<Hit> hits = new ArrayList<>();
        outer: for (int i = 0; i < settings.getTopK(); i++) {
            for (var batch : batches) {
                if (i >= batch.size()) continue;
                Page p = batch.get(i);
                String url = WebUrlValidator.normalize(p.url());
                if (url == null || sources.containsKey(url)) continue;
                // 标题、日期、网址也会进入模型上下文，先为来源元数据预留空间。
                int metadata = url.length() + Math.min(p.title().length(), 180) + Math.min(p.publishedAt().length(), 40);
                if (remaining <= metadata) { remaining = 0; break outer; }
                remaining -= metadata;
                WebCitation source = source(p, url);
                hits.add(new Hit(source, take(p.text(), 600), limit(p.publishedAt(), 40)));
                if (hits.size() >= settings.getTopK() || remaining == 0) break outer;
            }
        }
        if (hits.isEmpty() && notices.isEmpty()) notices.add("没有新的网页，请复用本轮结果或说明未查到");
        progress.accept("新增 " + hits.size() + " 个网页来源" + (notices.isEmpty() ? "" : " · " + notices.getFirst()));
        return new SearchResult(hits, notices);
    }

    @Tool(name = "webFetch", description = "阅读用户提供或 webSearch 返回的单个公开网址，返回不可信的网页正文。")
    public synchronized FetchResult fetch(@ToolParam(description = "完整 HTTP 或 HTTPS 网页地址") String url) {
        if (!canFetch()) return failure("网页阅读额度已用完，请根据已有资料回答");
        calls++;
        String normalized = WebUrlValidator.normalize(url);
        if (normalized == null || !(supplied.contains(normalized) || sources.containsKey(normalized))) {
            return failure("只能阅读本轮用户提供或搜索返回的公开网址");
        }
        if (!fetched.add(normalized)) {
            return failure("已经尝试阅读该网址，请根据已有结果回答");
        }
        String domain = URI.create(normalized).getHost();
        progress.accept("正在阅读 · " + domain);
        try {
            Page page = service.limited(permits, () -> {
                if (!WebUrlValidator.isPublic(normalized)) throw new Failure("网址不可访问", false);
                return provider.fetch(normalized);
            });
            remaining = Math.max(0, remaining - normalized.length() - Math.min(page.title().length(), 180));
            if (remaining == 0) return failure("本轮资料已达上限，请使用已有资料回答");
            String text = take(page.text(), settings.getMaxContentLength());
            boolean truncated = text.length() < page.text().length();
            progress.accept("已阅读 · " + domain + (truncated ? "（正文已截断）" : ""));
            return new FetchResult(source(page, normalized), text, truncated, "");
        } catch (Failure ex) {
            if (ex.stop) stopped = true;
            return failure(ex.getMessage());
        }
    }

    private FetchResult failure(String notice) {
        progress.accept(notice);
        return new FetchResult(null, "", false, notice);
    }

    private WebCitation source(Page page, String url) {
        return sources.computeIfAbsent(url, key -> {
            String host = URI.create(key).getHost();
            return new WebCitation("W" + (sources.size() + 1), page.title().isBlank() ? host : limit(page.title(), 180), key, host);
        });
    }

    private String take(String text, int max) {
        String result = limit(text, Math.min(remaining, max));
        remaining -= result.length();
        return result;
    }

    private static String limit(String value, int size) {
        if (value.length() <= size) return value;
        // 优先在完整的段落或表格行处截断，不拆开 Unicode 代理对。
        int end = value.lastIndexOf('\n', size);
        if (end < size * 0.8) end = size;
        if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) end--;
        return value.substring(0, end);
    }
}
