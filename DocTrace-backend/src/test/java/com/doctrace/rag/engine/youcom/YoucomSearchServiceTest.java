package com.doctrace.rag.engine.youcom;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.doctrace.rag.engine.web.WebSearchProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class YoucomSearchServiceTest {
    @EnableConfigurationProperties(WebSearchProperties.class)
    static class Config {}
    @ParameterizedTest
    @ValueSource(strings = {"local", "dev", "preview"})
    void loadsSharedSearchSettings(String profile) throws Exception {
        // 只向本机测试服务发送模拟密钥，验证配置加载、请求头和网页解析。
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var key = new AtomicReference<String>();
        var request = new AtomicReference<String>();
        server.createContext("/v1/search", exchange -> {
            try (exchange) {
                key.set(exchange.getRequestHeaders().getFirst("X-API-Key"));
                request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] response = """
                        {"results":{"web":[{"title":"示例","url":"https://example.org",
                            "contents":{"highlights":["网页片段"]}}]}}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.createContext("/v1/extract", exchange -> {
            try (exchange) {
                key.set(exchange.getRequestHeaders().getFirst("X-API-Key"));
                request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] response = """
                        {"url":"https://example.org/","title":"示例",
                         "contents":{"full_page":{"markdown":"# 正文"}}}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/search";
            new ApplicationContextRunner()
                    .withInitializer(new ConfigDataApplicationContextInitializer())
                    .withPropertyValues("spring.profiles.active=" + profile, "YOUCOM_ENABLED=true",
                            "YOUCOM_URL=" + url, "YOUCOM_API_KEY=test-key", "YOUCOM_TOP_K=3",
                            "YOUCOM_FETCH_URL=" + url.replace("/search", "/extract"))
                    .withUserConfiguration(Config.class)
                    .withBean(ObjectMapper.class, ObjectMapper::new)
                    .withBean(YoucomSearchService.class)
                    .run(context -> {
                        assertThat(context.getEnvironment().getProperty("web-search.youcom.search-url")).isEqualTo(url);
                        var settings = context.getBean(WebSearchProperties.class);
                        assertThat(settings.isEnabled()).isTrue();
                        var hits = context.getBean(YoucomSearchService.class).search("测试", settings.getTopK());
                        assertThat(key.get()).isEqualTo("test-key");
                        assertThat(new ObjectMapper().readTree(request.get()).path("count").asInt()).isEqualTo(3);
                        assertThat(hits).singleElement().satisfies(hit -> {
                            assertThat(hit.text()).contains("网页片段");
                            assertThat(hit.url()).isEqualTo("https://example.org/");
                        });
                        key.set(null);
                        var page = context.getBean(YoucomSearchService.class).fetch(hits.getFirst().url());
                        assertThat(key.get()).isEqualTo("test-key");
                        assertThat(page.text()).isEqualTo("# 正文");
                        assertThat(new ObjectMapper().readTree(request.get()).path("url").asText()).isEqualTo(page.url());
                    });
        } finally {
            server.stop(0);
        }
    }
}
