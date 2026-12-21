package com.doctrace.rag.engine.web;

import com.doctrace.rag.engine.web.WebSearchProvider.Page;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class WebToolsTest {
    private final WebSearchProvider provider = mock(WebSearchProvider.class);
    private final WebSearchProperties settings = new WebSearchProperties();

    private WebTools tools() {
        settings.setEnabled(true);
        settings.setProvider("test");
        when(provider.provider()).thenReturn("test");
        when(provider.available()).thenReturn(true);
        return new WebSearchService(settings, List.of(provider)).newRound("搜索", s -> {});
    }

    private Page page(String path) {
        return new Page("测试", "https://example.org/" + path, "资料内容", "");
    }

    @Test
    void mergesByRankAndKeepsSuccessfulResults() {
        settings.setTopK(3);
        when(provider.search("甲", 3)).thenReturn(List.of(page("a"),page("b")));
        when(provider.search("乙", 3)).thenReturn(List.of(page("c"),page("a#repeat")));
        when(provider.search("丙", 3)).thenThrow(new WebSearchProvider.Failure("超时", false));
        var round = tools();
        var result = round.search(List.of("甲","甲","乙","丙"));
        assertThat(result.results()).extracting(h -> h.source().url()).containsExactly(
                page("a").url(), page("c").url(), page("b").url());
        assertThat(result.notices()).contains("超时");
        assertThat(round.citations("确认 [W2] 未知 [W55]")).extracting(WebCitation::url).containsExactly(page("c").url());
        verify(provider).search("甲", 3);
    }

    @Test
    void enforcesRoundBudgetAcrossConcurrentCalls() throws Exception {
        settings.setMaxSearchRequests(1);
        var round = tools();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = pool.submit(() -> round.search(List.of("a","b")));
            var b = pool.submit(() -> round.search(List.of("c")));
            a.get();
            b.get();
        }
        verify(provider, times(1)).search(anyString(), anyInt());
        assertThat(round.canSearch()).isFalse();
    }

    @Test
    void blocksPrivateAndUnrelatedUrls() {
        var round = tools();
        for (var url : List.of("file:///x","https://localhost","https://10.0.0.7","http://[::1]/",
                "http://127.1","http://user@example.org","http://169.254.169.254","https://host.internal"))
            assertThat(WebUrlValidator.normalize(url)).isNull();
        assertThat(round.fetch("https://example.org/unknown").source()).isNull();
        verify(provider, never()).fetch(anyString());
    }

    @Test
    void repeatedQueriesAndBudgetAreScopedToOneRound() {
        when(provider.search("关键词", 10)).thenReturn(List.of(page("a")));
        var round = tools();
        round.search(List.of("关键词"));
        round.search(List.of(" 关键词 "));
        verify(provider).search("关键词", 10);
        assertThat(round.canFetch()).isTrue();
        assertThat(round.citations("参考 [W1]")).hasSize(1);
        var other = tools();
        assertThat(other.citations("参考 [W1]")).isEmpty();
        other.search(List.of("关键词"));
        verify(provider, times(2)).search("关键词", 10);
    }

    @Test
    void authFailureStopsBothTools() {
        when(provider.search(anyString(), anyInt())).thenThrow(new WebSearchProvider.Failure("鉴权失败", true));
        var round = tools();
        round.search(List.of("测试"));
        assertThat(round.canSearch()).isFalse();
        assertThat(round.canFetch()).isFalse();
    }
}
