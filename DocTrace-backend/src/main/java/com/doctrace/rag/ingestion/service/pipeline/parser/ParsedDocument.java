package com.doctrace.rag.ingestion.service.pipeline.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** 解析结果只保留可检索内容和来源信息，不将图片二进制、凭据等写入切片。 */
public record ParsedDocument(List<Block> blocks) {
    public enum Type { TEXT, TABLE, IMAGE }

    public record Block(Type type, String text, Map<String, Object> metadata) {
        public Block {
            metadata = Map.copyOf(metadata);
        }
    }

    public ParsedDocument {
        blocks = List.copyOf(blocks);
    }

    public static ParsedDocument text(String text) {
        return new ParsedDocument(List.of(new Block(Type.TEXT, text, Map.of())));
    }

    /** 拆出模型识别的 Markdown 表格，供切片器完整保留表头。 */
    private static final Pattern DIVIDER = Pattern.compile(
            "^\\s*\\|?\\s*:?-+:?\\s*(?:\\|\\s*:?-+:?\\s*)+\\|?\\s*$");

    public static List<Block> markdown(String text, Map<String, Object> metadata) {
        List<String> lines = text.lines().toList();
        List<Block> result = new ArrayList<>();
        int start = 0;
        for (int row = 1; row < lines.size(); row++) {
            if (!lines.get(row - 1).contains("|") || !DIVIDER.matcher(lines.get(row)).matches()) continue;
            add(result, Type.TEXT, lines, start, row - 1, metadata);
            int end = row + 1;
            while (end < lines.size() && lines.get(end).contains("|")) end++;
            add(result, Type.TABLE, lines, row - 1, end, metadata);
            start = end;
            row = end;
        }
        add(result, Type.TEXT, lines, start, lines.size(), metadata);
        return result;
    }

    private static void add(List<Block> blocks, Type type, List<String> lines, int start, int end,
                            Map<String, Object> metadata) {
        String value = String.join("\n", lines.subList(start, end)).strip();
        if (!value.isEmpty()) blocks.add(new Block(type, value, metadata));
    }
}
