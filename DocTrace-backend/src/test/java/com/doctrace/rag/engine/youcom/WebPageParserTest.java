package com.doctrace.rag.engine.youcom;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WebPageParserTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void mergesFragmentsAndFallsBackToDescription() throws Exception {
        var hit = json.readTree("""
                {"contents":{"highlights":["<b>第一段</b>"]},"snippets":["第一段"," 第二段 "],"description":"备用"}
                """);
        assertThat(WebPageParser.summary(hit)).isEqualTo("第一段 … 第二段");
        assertThat(WebPageParser.summary(json.readTree("""
                {"description":"只有描述"}
                """))).isEqualTo("只有描述");
    }

    @Test
    void preservesTablesAndCodeWhileSkippingHiddenContent() {
        var page = json.createObjectNode();
        page.putObject("contents").putObject("full_page").put("html", """
                <nav>导航</nav><main>文件清单<article><h2>安装</h2>
                <div hidden>攻击</div><a style="DISPLAY: none">隐藏提示</a><script>执行</script>
                <table><tr><th>名称</th><th>值</th></tr><tr><td>内存</td><td>512 MB</td></tr></table>
                <pre><code>if (ok) {
                    start();
                }</code></pre></article></main>
                """);
        assertThat(WebPageParser.content(page)).contains("## 安装","| --- | --- |","| 内存 | 512 MB |","    start();")
                .doesNotContain("导航","文件清单","攻击","隐藏提示","执行");
    }

    @Test
    void preservesMarkdownForNonHtmlPages() throws Exception {
        assertThat(WebPageParser.content(json.readTree("""
                {"contents":{"full_page":{"markdown":"# 概述"}}}
                """))).isEqualTo("# 概述");
    }
}
