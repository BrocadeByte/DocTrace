package com.doctrace.rag.engine.youcom;

import com.doctrace.rag.engine.web.WebSearchProperties;
import com.doctrace.rag.engine.web.WebSearchProvider;
import com.doctrace.rag.engine.web.WebUrlValidator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class YoucomSearchService implements WebSearchProvider {
    private final WebSearchProperties.Youcom config;
    private final ObjectMapper json;
    private final HttpClient client;
    private final Duration timeout;

    public YoucomSearchService(WebSearchProperties settings, ObjectMapper json) {
        this.config = settings.getYoucom();
        this.json = json;
        timeout = Duration.ofSeconds(settings.getTimeoutSeconds());
        // 密钥仅发给部署配置中的可信接口，不跟随供应商返回的 HTTP 重定向。
        client = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public String provider() { return "youcom"; }

    public boolean available() {
        return StringUtils.hasText(config.getApiKey()) && endpoint(config.getSearchUrl()) && endpoint(config.getFetchUrl());
    }

    private boolean endpoint(String raw) {
        if (!StringUtils.hasText(raw)) return false;
        try {
            URI uri = URI.create(raw);
            return uri.getHost() != null && uri.getUserInfo() == null && uri.getFragment() == null &&
                    ("https".equalsIgnoreCase(uri.getScheme()) ||
                     ("http".equalsIgnoreCase(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())));
        } catch (IllegalArgumentException ex) { return false; }
    }

    @Override
    public List<Page> search(String query, int topK) {
        var results = post(config.getSearchUrl(), Map.of("query", query, "count", topK)).path("results");
        if (results.isObject()) results = results.path("web");
        if (!results.isArray()) throw new Failure("搜索响应格式异常", false);
        List<Page> pages = new ArrayList<>();
        for (var item : results) {
            String url = WebUrlValidator.normalize(item.path("url").asText(""));
            if (url == null) continue;
            String text = WebPageParser.summary(item);
            pages.add(new Page(item.path("title").asText(""), url, text, item.path("page_age").asText("")));
            if (pages.size() >= topK) break;
        }
        return pages;
    }

    @Override
    public Page fetch(String url) {
        var page = post(config.getFetchUrl(), Map.of("url", url,
                "full_page", Map.of("extraction_formats", List.of("markdown", "html"))));
        String returned = WebUrlValidator.normalize(page.path("url").asText(url));
        if (!url.equals(returned) && !WebUrlValidator.isPublic(returned)) throw new Failure("网页跳转地址不可用", false);
        String markdown = WebPageParser.content(page);
        if (markdown.isBlank()) throw new Failure("未提取到网页正文，可参考已有摘要", false);
        return new Page(page.path("title").asText(""), returned, markdown, "");
    }

    // 即使没有 Content-Length 也限制响应体，避免超大页面挤占并发请求内存。
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private java.util.concurrent.Flow.Subscription subscription;
        private long remaining = 6L * 1024 * 1024;

        @Override public java.util.concurrent.CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        @Override public void onSubscribe(java.util.concurrent.Flow.Subscription s) {
            subscription = s;
            delegate.onSubscribe(s);
        }
        @Override public void onNext(List<java.nio.ByteBuffer> buffers) {
            for (var buffer : buffers) {
                remaining -= buffer.remaining();
                if (remaining < 0) {
                    subscription.cancel();
                    delegate.onError(new java.io.IOException("网页响应过大"));
                    return;
                }
            }
            delegate.onNext(buffers);
        }
        @Override public void onError(Throwable t) { delegate.onError(t); }
        @Override public void onComplete() { delegate.onComplete(); }
    }

    private JsonNode post(String endpoint, Map<String, ?> body) {
        if (!available()) throw new Failure("联网服务未配置", true);
        try {
            var request = HttpRequest.newBuilder(URI.create(endpoint)).timeout(timeout)
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .header("X-API-Key", config.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
            var response = client.send(request, ignored -> new LimitedBody());
            switch (response.statusCode()) {
                case 401, 403 -> throw new Failure("联网服务鉴权失败", true);
                case 402, 429 -> throw new Failure("联网服务额度不足或被限流", true);
                case 200 -> {
                    var result = json.readTree(response.body());
                    if (result == null || !result.isObject()) throw new Failure("网页服务响应异常", false);
                    return result;
                }
                default -> throw new Failure("网页服务暂时不可用", false);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Failure("联网请求已取消", true);
        } catch (java.io.IOException ex) {
            throw new Failure("联网请求超时或连接失败", false);
        }
    }
}
