package com.doctrace.rag.ingestion.service.pipeline.parser;

import com.doctrace.rag.common.exception.BusinessException;
import org.apache.poi.openxml4j.exceptions.NotOfficeXmlFileException;
import org.apache.poi.xwpf.usermodel.*;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipException;

import static com.doctrace.rag.ingestion.service.pipeline.parser.ParsedDocument.*;

/** 按 Word XML 中的正文顺序读取段落和原生表格，只有嵌入的图片需要视觉识别。 */
public class DocxDocumentParser implements DocumentParser {
    private static final Pattern HEADING = Pattern.compile("(?i)(?:heading|标题)\\s*([1-9])");

    @Override
    public boolean supports(String extension) {
        return "docx".equalsIgnoreCase(extension);
    }

    @Override
    public ParsedDocument parse(InputStream input, VisionSession vision) {
        try (var doc = new XWPFDocument(input)) {
            return new Body(vision).read(doc);
        } catch (NotOfficeXmlFileException | ZipException ex) {
            throw new BusinessException("无效 DOCX 文件：文件内容不是合法的 Word 文档", ex);
        } catch (IOException ex) {
            throw new BusinessException("DOCX 文档解析失败", ex);
        }
    }

    /** 所有状态仅在一份文档内共享，避免并行上传时混用图片与标题。 */
    private static final class Body {
        private final VisionSession vision;
        private final List<Block> blocks = new ArrayList<>();
        private StringJoiner paragraphs = new StringJoiner("\n\n");
        private static final int MAX_IMAGE_BYTES = 12 << 20;
        private final Map<String, String> descriptions = new HashMap<>();
        private final NavigableMap<Integer, String> headings = new TreeMap<>();
        private String previous = "";

        Body(VisionSession vision) {
            this.vision = vision;
        }

        ParsedDocument read(XWPFDocument doc) {
            var elements = doc.getBodyElements();
            for (int i = 0; i < elements.size(); i++) {
                var element = elements.get(i);
                if (element instanceof XWPFParagraph paragraph) {
                    String next = i + 1 < elements.size() && elements.get(i + 1) instanceof XWPFParagraph after
                            ? after.getText() : "";
                    paragraph(paragraph, next);
                } else if (element instanceof XWPFTable table) {
                    flush();
                    String content = table(table);
                    if (!content.isBlank()) blocks.add(new Block(Type.TABLE, content, metadata()));
                }
            }
            flush();
            return vision.finish(new ParsedDocument(blocks));
        }

        private void paragraph(XWPFParagraph paragraph, String next) {
            String value = paragraph.getText().strip();
            String style = paragraph.getStyle();
            if (style != null) {
                var styles = paragraph.getDocument().getStyles();
                var wordStyle = styles == null ? null : styles.getStyle(style);
                var match = HEADING.matcher(wordStyle == null || wordStyle.getName() == null ? style : wordStyle.getName());
                if (match.matches() && !value.isBlank()) {
                    flush();
                    int level = Integer.parseInt(match.group(1));
                    headings.tailMap(level, true).clear();
                    headings.put(level, value);
                    paragraphs.add("#".repeat(Math.min(level, 6)) + " " + value);
                } else if (!value.isBlank()) paragraphs.add(value);
            } else if (!value.isBlank()) paragraphs.add(value);

            for (var run : paragraph.getRuns()) {
                for (var picture : run.getEmbeddedPictures()) {
                    var data = picture.getPictureData();
                    if (data == null) continue;
                    String context = "Word 图片。上文：" + shortText(previous) + "\n所在段落：" + shortText(value)
                            + "\n下文：" + shortText(next);
                    String description = describe(data, context);
                    if (description.isBlank()) {
                        vision.missing(false);
                        continue;
                    }
                    flush();
                    var meta = metadata();
                    meta.put("parseMethod", "VISION");
                    // 原图已随 DOCX 存在 MinIO，以包内路径定位，无需额外复制或公开访问链接。
                    meta.put("imagePart", data.getPackagePart().getPartName().getName());
                    // 内嵌图片也可能是表格截图，按表格规则切分，保留包内图片路径。
                    for (Block block : ParsedDocument.markdown(description, meta)) {
                        blocks.add(block.type() == Type.TABLE ? block : new Block(Type.IMAGE, block.text(), meta));
                    }
                }
            }
            if (!value.isBlank()) previous = value;
        }

        private String shortText(String value) {
            return value.substring(0, Math.min(value.length(), 240));
        }

        private Map<String, Object> metadata() {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("parseMethod", "POI");
            if (!headings.isEmpty()) meta.put("sectionPath", String.join(" / ", headings.values()));
            return meta;
        }

        private void flush() {
            if (paragraphs.length() == 0) return;
            blocks.add(new Block(Type.TEXT, paragraphs.toString(), metadata()));
            paragraphs = new StringJoiner("\n\n");
        }

        private String describe(XWPFPictureData data, String context) {
            String part = data.getPackagePart().getPartName().getName();
            // 同一份 Word 可能多次引用同一张图，复用本次解析结果。
            return descriptions.computeIfAbsent(part, key -> {
                if (!vision.available() || data.getPackagePart().getSize() > MAX_IMAGE_BYTES) return "";
                byte[] bytes = data.getData();
                if (bytes.length > MAX_IMAGE_BYTES) return "";
                try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                    var readers = ImageIO.getImageReaders(stream);
                    if (!readers.hasNext()) return "";
                    var reader = readers.next();
                    try {
                        reader.setInput(stream);
                        int width = reader.getWidth(0), height = reader.getHeight(0);
                        if (Math.max(width, height) < 48 || (long) width * height > 25_000_000) return "";
                        String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                        if ("jpeg".equals(format) || "png".equals(format)) {
                            return vision.describe(bytes, "image/" + format, context);
                        }
                        var converted = new ByteArrayOutputStream();
                        ImageIO.write(reader.read(0), "png", converted);
                        return vision.describe(converted.toByteArray(), "image/png", context);
                    } finally {
                        reader.dispose();
                    }
                } catch (IOException ex) {
                    return "";
                }
            });
        }

        /** 横向合并按跨度展开，纵向合并沿用上行对应列，确保拆分后仍有列语义。 */
        private String table(XWPFTable table) {
            List<List<String>> rows = new ArrayList<>();
            int width = 0;
            for (var row : table.getRows()) {
                List<String> cells = new ArrayList<>();
                for (var cell : row.getTableCells()) {
                    var props = cell.getCTTc().getTcPr();
                    int span = props != null && props.isSetGridSpan()
                            ? Math.clamp(props.getGridSpan().getVal().longValue(), 1, 256) : 1;
                    String value = cellText(cell).replace("|", "\\|").replaceAll("\\R", "<br>");
                    boolean continuation = props != null && props.isSetVMerge()
                            && !"restart".equals(String.valueOf(props.getVMerge().getVal()));
                    for (int n = 0; n < span; n++) {
                        if (continuation && value.isBlank() && !rows.isEmpty() && cells.size() < rows.getLast().size()) {
                            cells.add(rows.getLast().get(cells.size()));
                        } else cells.add(value);
                    }
                }
                if (!cells.isEmpty()) rows.add(cells);
                width = Math.max(width, cells.size());
            }
            if (rows.isEmpty() || rows.stream().flatMap(Collection::stream).allMatch(String::isBlank)) return "";
            var markdown = new StringJoiner("\n");
            for (int n = 0; n < rows.size(); n++) {
                var row = rows.get(n);
                while (row.size() < width) row.add("");
                markdown.add("| " + String.join(" | ", row) + " |");
                if (n == 0) markdown.add("|" + " --- |".repeat(width));
            }
            return markdown.toString();
        }

        private String cellText(XWPFTableCell cell) {
            var result = new StringJoiner(" ");
            for (var item : cell.getBodyElements()) {
                if (item instanceof XWPFParagraph paragraph) {
                    result.add(paragraph.getText());
                    for (var run : paragraph.getRuns()) {
                        for (var pic : run.getEmbeddedPictures()) {
                            if (pic.getPictureData() != null) {
                                result.add(describe(pic.getPictureData(), "表格内图片：" + shortText(paragraph.getText())));
                            }
                        }
                    }
                } else if (item instanceof XWPFTable nested) result.add(table(nested));
            }
            return result.toString().strip();
        }
    }
}
