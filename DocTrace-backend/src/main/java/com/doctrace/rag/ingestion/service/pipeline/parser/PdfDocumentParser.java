package com.doctrace.rag.ingestion.service.pipeline.parser;

import com.doctrace.rag.common.exception.BusinessException;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.util.*;

/** 普通页在本地提取，复杂页只采用一份内容，避免原文和模型结果重复入库。 */
public class PdfDocumentParser implements DocumentParser {
    @Override
    public boolean supports(String extension) {
        return "pdf".equalsIgnoreCase(extension);
    }

    @Override
    public ParsedDocument parse(InputStream input, VisionSession vision) {
        try (PDDocument pdf = PDDocument.load(input, MemoryUsageSetting.setupMixed(32L << 20))) {
            var extractor = new Pages(pdf, vision);
            extractor.setSortByPosition(true);
            extractor.writeText(pdf, Writer.nullWriter());
            return vision.finish(new ParsedDocument(extractor.blocks));
        } catch (IOException ex) {
            throw new BusinessException("PDF 文档解析失败", ex);
        }
    }

    /** 遍历一次页面树，每页处理完立即丢弃字形坐标和渲染结果。 */
    private static final class Pages extends PDFTextStripper {
        private final PDFRenderer renderer;
        private final VisionSession vision;
        private final List<ParsedDocument.Block> blocks = new ArrayList<>();
        private final List<TextPosition> positions = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();

        Pages(PDDocument pdf, VisionSession vision) throws IOException {
            renderer = new PDFRenderer(pdf);
            renderer.setSubsamplingAllowed(true);
            this.vision = vision;
        }

        @Override protected void writeString(String value, List<TextPosition> glyphs) {
            positions.addAll(glyphs);
            text.append(value);
        }
        @Override protected void writeWordSeparator() { text.append(' '); }
        @Override protected void writeLineSeparator() { text.append('\n'); }
        @Override protected void writeParagraphEnd() { text.append('\n'); }

        @Override
        protected void endPage(PDPage page) throws IOException {
            int number = getCurrentPageNo();
            String local = text.toString().strip();
            text.setLength(0);
            var layout = new PdfPageAnalyzer(page);
            layout.processPage(page);
            var kind = layout.classify(local, PdfPageAnalyzer.hasAlignedColumns(positions));
            positions.clear();
            if (kind == PdfPageAnalyzer.Kind.BLANK) return;
            var meta = new LinkedHashMap<String, Object>();
            meta.put("pageNumber", number);
            meta.put("pageType", kind.name());
            boolean complex = kind != PdfPageAnalyzer.Kind.TEXT;
            if (complex && vision.available()) {
                String output = "";
                try {
                    output = vision.describe(render(page, number), "image/png", "PDF 第 " + number + " 页");
                } catch (IOException | IllegalArgumentException ex) {
                    // 损坏的图形不应导致整份仍有文本层的文档无法解析。
                    meta.put("renderFailed", true);
                }
                if (!output.isBlank()) {
                    meta.put("parseMethod", "VISION");
                    blocks.addAll(ParsedDocument.markdown(output, meta));
                    return;
                }
            }
            if (complex) vision.missing(local.isBlank() && kind == PdfPageAnalyzer.Kind.SCANNED);
            if (!local.isBlank()) {
                meta.put("parseMethod", complex ? "PDFBOX_FALLBACK" : "PDFBOX");
                blocks.add(new ParsedDocument.Block(ParsedDocument.Type.TEXT, local, meta));
            }
        }

        private byte[] render(PDPage page, int number) throws IOException {
            // 基准 150 DPI，限制超大工程图的长边和总像素，避免单页消耗过多堆内存。
            var box = page.getCropBox();
            double width = box.getWidth(), height = box.getHeight();
            if (width <= 0 || height <= 0) throw new IOException("PDF 页面尺寸无效");
            float scale = (float) Math.min(150.0 / 72, Math.min(3600 / Math.max(width, height),
                    Math.sqrt(6_000_000 / (width * height))));
            var image = renderer.renderImage(number - 1, scale);
            try (var out = new ByteArrayOutputStream()) {
                ImageIO.write(image, "png", out);
                return out.toByteArray();
            } finally {
                image.flush();
            }
        }
    }
}
