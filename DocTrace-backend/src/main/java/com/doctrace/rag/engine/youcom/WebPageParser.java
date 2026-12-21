package com.doctrace.rag.engine.youcom;

import com.fasterxml.jackson.databind.JsonNode;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** 从供应商响应中提取不可信的外部资料，不请求网页里的资源。 */
final class WebPageParser {
    private WebPageParser() {}

    static String summary(JsonNode item) {
        var fragments = new LinkedHashSet<String>();
        add(fragments, item.path("summary").asText(""));
        for (var s : item.path("contents").path("highlights")) add(fragments, s.asText(""));
        for (var s : item.path("snippets")) add(fragments, s.asText(""));
        if (fragments.isEmpty()) add(fragments, item.path("description").asText(""));
        return String.join(" … ", fragments);
    }

    private static void add(Set<String> fragments, String raw) {
        if (raw.isBlank()) return;
        String clean = Jsoup.parseBodyFragment(raw).text().strip();
        if (!clean.isBlank()) fragments.add(clean);
    }

    static String content(JsonNode page) {
        var contents = page.path("contents");
        var full = contents.path("full_page");
        String html = full.path("html").asText(contents.path("html").asText(""));
        String markdown = full.path("markdown").asText(contents.path("markdown").asText(""));
        if (html.isBlank() || html.length() > 2_000_000) return markdown.strip();
        var body = Jsoup.parse(html).body();
        body.select("script,style,template,iframe,object,embed,svg,canvas,noscript,form,button,nav,footer,aside,"
                + "[hidden],[inert],[aria-hidden=true],[role=navigation],[role=banner],[role=contentinfo],"
                + ".advertisement,.cookie-banner,.sidebar,.sr-only").remove();
        for (var element : body.select("[style]")) {
            String style = element.attr("style").toLowerCase(Locale.ROOT).replaceAll("\\s+", "") + ";";
            if (style.contains("display:none") || style.contains("visibility:hidden") || style.contains("opacity:0;"))
                element.remove();
        }
        // 唯一的文章区域通常是正文，多篇并列时保留整个主区域。
        var articles = body.select("article");
        Element root = articles.size() == 1 ? articles.first() : body.selectFirst("main,[role=main],.article-content");
        var output = new StringBuilder();
        render(root == null ? body : root, output, 0);
        return output.toString().strip();
    }

    private static void render(Node node, StringBuilder out, int depth) {
        if (depth > 100 || out.length() > 100_000) return;
        if (node instanceof TextNode text) {
            out.append(text.text());
            return;
        }
        if (!(node instanceof Element el)) return;
        String tag = el.normalName();
        if ("pre".equals(tag)) {
            out.append("\n\n~~~\n").append(el.wholeText().stripTrailing()).append("\n~~~\n\n");
            return;
        }
        if ("table".equals(tag)) {
            out.append("\n\n");
            boolean first = true;
            for (var tr : el.select("tr")) {
                var cells = tr.children().stream().filter(c -> c.is("td,th")).toList();
                if (cells.isEmpty()) continue;
                out.append("| ").append(cells.stream().map(c -> c.text().replace("|", "\\|"))
                        .collect(Collectors.joining(" | "))).append(" |\n");
                if (first) out.append("|").append(" --- |".repeat(cells.size())).append('\n');
                first = false;
            }
            out.append('\n');
            return;
        }
        boolean heading = tag.matches("h[1-6]");
        boolean block = el.isBlock() || tag.equals("br");
        if (block && !out.isEmpty() && out.charAt(out.length()-1) != '\n') out.append('\n');
        if (heading) out.append("#".repeat(tag.charAt(1) - '0')).append(' ');
        if (tag.equals("li")) out.append("- ");
        if (tag.equals("code")) out.append((char) 96);
        if (tag.equals("img")) out.append(el.attr("alt"));
        for (Node child : el.childNodes()) render(child, out, depth + 1);
        if (tag.equals("code")) out.append((char) 96);
        if (block && !out.isEmpty() && out.charAt(out.length()-1) != '\n') out.append('\n');
    }
}
