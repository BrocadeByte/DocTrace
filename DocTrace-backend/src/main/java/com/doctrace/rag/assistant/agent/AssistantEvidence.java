package com.doctrace.rag.assistant.agent;

import com.doctrace.rag.assistant.model.vo.tool.KnowledgeBaseSearchToolResponse.Evidence;
import com.doctrace.rag.qa.model.vo.AskQuestionResponse.Citation;
import com.doctrace.rag.assistant.support.config.AssistantPromptContextBuilder;
import com.doctrace.rag.qa.rag.HybridChunkRetrievalService.SourceSpan;
import org.springframework.ai.document.Document;

import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** 模型只选择本轮编号和引文，数据库定位信息始终由后端提供。 */
final class AssistantEvidence implements Consumer<String> {
    private static final int LIMIT = 400;
    private static final Pattern FOOTER = Pattern.compile("\\[\\[(?:K\\d|NONE)");
    private static final Pattern MARK = Pattern.compile("\\[\\[(K\\d{1,8})\\s*[|｜](.{1,1200}?)]]", Pattern.DOTALL);
    private static final Pattern HEADING = Pattern.compile("(?:#{1,6}\\s+|[一二三四五六七八九十百〇零]+、|第[一二三四五六七八九十百〇零0-9]+[章节篇])[^\\n。！？；：]{1,60}");
    private record Key(long documentId, long chunkId) {}
    record Answer(String text, List<Citation> citations) {}

    static List<Evidence> sources(List<Document> documents) {
        var index = new LinkedHashMap<Key, Evidence>();
        for (var doc : documents) {
            var meta = doc.getMetadata();
            if (!(meta.get("documentId") instanceof Number id) || !(meta.get("fileName") instanceof String name)
                    || name.isBlank() || doc.getText() == null) continue;
            double score = meta.get("score") instanceof Number s ? s.doubleValue() : 0;
            String text = doc.getText();
            if (meta.get("sourceSpans") instanceof List<?> spans) {
                for (var item : spans) {
                    if (!(item instanceof SourceSpan span) || span.start() < 0 || span.end() > text.length()
                            || span.start() >= span.end()) continue;
                    add(index, new Key(id.longValue(), span.chunkId()), span.chunkIndex(), name, score,
                            text.substring(span.start(), span.end()));
                }
            } else if (meta.get("chunkId") instanceof Number chunk) {
                // 全局概览本身只含单个片段。
                String header = "文件名：" + name + "\n";
                add(index, new Key(id.longValue(), chunk.longValue()),
                        meta.get("chunkIndex") instanceof Number n ? n.intValue() : null, name, score,
                        text.startsWith(header) ? text.substring(header.length()) : text);
            }
        }
        return List.copyOf(index.values());
    }

    private static void add(Map<Key, Evidence> index, Key key, Integer position, String name, double score, String text) {
        if (!text.isBlank()) index.computeIfAbsent(key, k -> new Evidence("K" + (index.size() + 1),
                name, text.strip(), key.documentId(), key.chunkId(), position, score));
    }

    private final Consumer<String> downstream;
    private String pending = "";
    private boolean inFooter;

    AssistantEvidence(Consumer<String> downstream) {
        this.downstream = downstream;
    }

    /** 保留分片末尾可能未完成的前缀，避免内部引文进入流式正文。 */
    @Override public void accept(String delta) {
        if (inFooter || downstream == null) return;
        String buffer = pending + delta;
        var footer = FOOTER.matcher(buffer);
        int end = buffer.length();
        if (footer.find()) {
            inFooter = true;
            end = footer.start();
        } else {
            for (String prefix : List.of("[[NON", "[[NO", "[[N", "[[K", "[[", "[")) {
                if (buffer.endsWith(prefix)) {
                    end -= prefix.length();
                    break;
                }
            }
        }
        pending = inFooter ? "" : buffer.substring(end);
        if (end > 0) downstream.accept(buffer.substring(0, end));
    }

    Answer resolve(String raw, List<Evidence> sources) {
        if (!pending.isEmpty() && downstream != null) downstream.accept(pending);
        var footer = FOOTER.matcher(raw);
        if (!footer.find()) return new Answer(raw.strip(), List.of());
        String body = raw.substring(0, footer.start()).strip();
        if (raw.startsWith("[[NONE]]", footer.start()) || body.equals(AssistantPromptContextBuilder.NO_EVIDENCE))
            return new Answer(body, List.of());
        var citations = new ArrayList<Citation>();
        var marks = MARK.matcher(raw).region(footer.start(), raw.length());
        while (marks.find()) {
            String id = marks.group(1);
            for (var source : sources) {
                if (source.evidenceId().equals(id)) {
                    verify(source, marks.group(2).strip(), citations);
                    break;
                }
            }
        }
        // 单独的章节标题不能为正文中未出现的条款提供依据。用户明确询问标题时允许逐字引用。
        if (body.contains("未记载") || body.contains("未找到") || body.contains("没有记载") || body.contains("未提及"))
            citations.removeIf(c -> HEADING.matcher(c.snippet()).matches() && !body.contains(c.snippet()));
        return new Answer(body, List.copyOf(citations));
    }

    private void verify(Evidence source, String quote, List<Citation> citations) {
        String text = source.snippet();
        String compact = quote.replaceAll("\\s+", "");
        if (compact.length() < 3) return;
        int start = text.indexOf(quote);
        int end = start + quote.length();
        if (start < 0) {
            // 仅容忍空白差异，数值、文字和标点仍须逐字对应。
            StringBuilder flat = new StringBuilder();
            int[] offsets = new int[text.length()];
            for (int i = 0; i < text.length(); i++) {
                if (!Character.isWhitespace(text.charAt(i))) {
                    offsets[flat.length()] = i;
                    flat.append(text.charAt(i));
                }
            }
            int pos = flat.indexOf(compact);
            if (pos < 0) return;
            start = offsets[pos];
            end = offsets[pos + compact.length() - 1] + 1;
        }
        String original = text.substring(start, end);
        if (citations.stream().anyMatch(c -> c.documentId().equals(source.documentId())
                && c.chunkId().equals(source.chunkId()) && c.snippet().contains(original))) return;
        citations.add(new Citation(source.documentId(), source.chunkId(), source.chunkIndex(),
                source.fileName(), source.score(), excerpt(text, start, end)));
    }

    static String excerpt(String text, int start, int end) {
        // 优先显示完整段落，尤其避免把相邻设备或批次的数字混在同一卡片内。
        int paragraph = text.lastIndexOf("\n\n", start);
        int after = text.indexOf("\n\n", end);
        String block = text.substring(paragraph < 0 ? 0 : paragraph + 2, after < 0 ? text.length() : after).strip();
        if (block.codePointCount(0, block.length()) <= LIMIT) return block;
        int length = text.codePointCount(0, text.length());
        int from = text.codePointCount(0, start);
        int width = LIMIT - 2;
        int spare = Math.max(0, width - text.codePointCount(start, end));
        int left = Math.clamp(from - spare / 2, 0, length - width);
        int right = left + width;
        return (left > 0 ? "…" : "") + text.substring(text.offsetByCodePoints(0, left),
                text.offsetByCodePoints(0, right)) + (right < length ? "…" : "");
    }
}
