package com.doctrace.rag.ingestion;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.ingestion.service.pipeline.parser.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.model.ChatModel;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.doctrace.rag.document.mapper.DocumentMapper;
import com.doctrace.rag.document.service.DocumentPreviewService;
import com.doctrace.rag.group.service.GroupMembershipService;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import com.doctrace.rag.document.model.entity.DocumentEntity;
import com.doctrace.rag.engine.storage.ObjectStorageService;
import com.doctrace.rag.ingestion.mapper.DocumentChunkMapper;
import com.doctrace.rag.ingestion.model.entity.DocumentChunkEntity;
import com.doctrace.rag.ingestion.service.EtlDocumentIngestionProcessor;
import com.doctrace.rag.ingestion.service.pipeline.ChunkService;
import com.doctrace.rag.ingestion.service.pipeline.transformer.*;
import com.doctrace.rag.ingestion.vector.VectorIngestionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.retry.support.RetryTemplate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class MultimodalDocumentTest {
    // 仅生成合成文档，测试代码不会读取或上传本地用户的文件。
    private BufferedImage diagram(String code) {
        var image = new BufferedImage(960, 320, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 960, 320);
        g.setColor(Color.BLACK);
        g.setFont(new Font("SansSerif", Font.BOLD, 52));
        g.drawString("FUSE " + code, 64, 105);
        g.drawRect(34, 32, 355, 105);
        g.drawLine(389, 84, 530, 84);
        g.drawLine(510, 64, 530, 84);
        g.drawLine(510, 104, 530, 84);
        g.drawRect(530, 32, 400, 105);
        g.drawString("LEFT LAMP", 565, 105);
        g.drawString("Voltage: 12 V", 60, 254);
        g.dispose();
        return image;
    }

    private byte[] word() throws IOException {
        try (var doc = new XWPFDocument(); var out = new ByteArrayOutputStream()) {
            var title = doc.createParagraph();
            title.setStyle("Heading1");
            title.createRun().setText("维修手册");
            doc.createParagraph().createRun().setText("下图是电路示意图");
            var png = new ByteArrayOutputStream();
            ImageIO.write(diagram("F37"), "png", png);
            try {
                doc.createParagraph().createRun().addPicture(new ByteArrayInputStream(png.toByteArray()),
                        XWPFDocument.PICTURE_TYPE_PNG, "diagram.png", Units.toEMU(480), Units.toEMU(160));
            } catch (org.apache.poi.openxml4j.exceptions.InvalidFormatException ex) {
                throw new IOException(ex);
            }
            doc.createParagraph().createRun().setText("图一 接线关系");
            var table = doc.createTable(3, 2);
            String[] values = {"零件", "价格", "灯泡", "148", "保险丝", "22"};
            for (int n = 0; n < values.length; n++) table.getRow(n / 2).getCell(n % 2).setText(values[n]);
            doc.write(out);
            return out.toByteArray();
        }
    }

    private void line(PDPageContentStream pen, int x, int y, String text) throws IOException {
        pen.beginText();
        pen.setFont(PDType1Font.HELVETICA, 17);
        pen.newLineAtOffset(x, y);
        pen.showText(text);
        pen.endText();
    }

    private byte[] pdf(boolean scan) throws IOException {
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            if (!scan) {
                var plain = new PDPage();
                doc.addPage(plain);
                try (var pen = new PDPageContentStream(doc, plain)) {
                    line(pen, 60, 710, "Ordinary text only");
                }
                doc.addPage(new PDPage());
            }
            var page = new PDPage();
            doc.addPage(page);
            try (var pen = new PDPageContentStream(doc, page)) {
                var image = LosslessFactory.createFromImage(doc, diagram(scan ? "F83" : "F62"));
                if (scan) {
                    pen.drawImage(image, 0, 0, 612, 792);
                } else {
                    line(pen, 60, 730, "Lighting manual");
                    pen.drawImage(image, 40, 510, 510, 170);
                    String[] cells = {"Part", "Price", "Lamp", "175", "Fuse", "36"};
                    for (int n = 0; n < cells.length; n++) {
                        int x = 60 + 230 * (n % 2), y = 420 - 50 * (n / 2);
                        pen.addRect(x, y, 230, 50);
                        pen.stroke();
                        line(pen, x + 12, y + 16, cells[n]);
                    }
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void wordKeepsOrderTableAndImageContext() throws Exception {
        var calls = new AtomicInteger();
        var result = new DocxDocumentParser().parse(new ByteArrayInputStream(word()),
                new VisionSession((bytes, mime, context) -> {
                    calls.incrementAndGet();
                    assertThat(context).contains("下图是电路示意图", "图一 接线关系");
                    assertThat(ImageIO.read(new ByteArrayInputStream(bytes)).getWidth()).isEqualTo(960);
                    return "F37 连接左灯";
                }, 5));
        assertThat(calls.get()).isOne();
        assertThat(result.blocks()).extracting(ParsedDocument.Block::type).containsExactly(
                ParsedDocument.Type.TEXT, ParsedDocument.Type.IMAGE, ParsedDocument.Type.TEXT, ParsedDocument.Type.TABLE);
        assertThat(result.blocks().get(1).metadata()).containsEntry("sectionPath", "维修手册").containsKey("imagePart");
        assertThat(result.blocks().getLast().text()).contains("| 零件 | 价格 |", "| 灯泡 | 148 |", "| 保险丝 | 22 |");
    }

    @Test
    void pdfRendersOnlyComplexPagesAndAvoidsDuplicateText() throws Exception {
        var calls = new AtomicInteger();
        var result = new PdfDocumentParser().parse(new ByteArrayInputStream(pdf(false)),
                new VisionSession((bytes, mime, context) -> {
                    calls.incrementAndGet();
                    assertThat(context).contains("3");
                    assertThat(ImageIO.read(new ByteArrayInputStream(bytes)).getWidth()).isGreaterThan(1000);
                    return "Lighting manual\nF62\n\n| Part | Price |\n| --- | --- |\n| Lamp | 175 |";
                }, 5));
        assertThat(calls.get()).isOne();
        assertThat(result.blocks()).hasSize(3);
        assertThat(result.blocks().getFirst().metadata()).containsEntry("pageNumber", 1).containsEntry("parseMethod","PDFBOX");
        assertThat(result.blocks().getLast().metadata()).containsEntry("pageNumber", 3).containsEntry("pageType", "TABLE");
        assertThat(result.blocks().getLast().type()).isEqualTo(ParsedDocument.Type.TABLE);
    }

    private DocumentVision vision(ChatModel chat, boolean enabled, String model, String url, String key,
                                  int limit, int timeout, int concurrency) {
        var env = new org.springframework.mock.env.MockEnvironment()
                .withProperty("document.vision.max-images", String.valueOf(limit))
                .withProperty("document.vision.timeout-seconds", String.valueOf(timeout))
                .withProperty("document.vision.max-concurrency", String.valueOf(concurrency));
        var service = new com.doctrace.rag.settings.ServiceClients(env,
                new com.doctrace.rag.engine.web.WebSearchProperties(), new com.fasterxml.jackson.databind.ObjectMapper());
        var spec = new com.doctrace.rag.settings.AiSettings.Spec(url.isBlank() ? "reuse" : "openai",
                url, model, null, enabled, "", key, List.of());
        return service.vision(spec, chat, false);
    }

    @Test
    void failedVisionRetainsNativeTextButNeverIndexesBlankScans() throws Exception {
        var vision = new VisionSession((bytes, mime, context) -> { throw new IOException("private"); }, 5);
        var mixed = new PdfDocumentParser().parse(new ByteArrayInputStream(pdf(false)), vision);
        assertThat(mixed.blocks().getLast().text()).contains("Lighting manual");
        assertThat(mixed.blocks().getLast().metadata()).containsEntry("parseMethod", "PDFBOX_FALLBACK");
        assertThatThrownBy(() -> new PdfDocumentParser().parse(new ByteArrayInputStream(pdf(true)), vision))
                .isInstanceOf(BusinessException.class).hasMessageContaining("视觉服务不可用").hasMessageNotContaining("private");
        assertThat(new DocxDocumentParser().parse(new ByteArrayInputStream(word())).blocks())
                .extracting(ParsedDocument.Block::type).doesNotContain(ParsedDocument.Type.IMAGE);
    }

    @Test
    void defaultAndNamedModelsReceiveImageWithoutLeakingKeys() {
        var chat = mock(ChatModel.class);
        var prompts = new ArrayList<Prompt>();
        when(chat.call(any(Prompt.class))).thenAnswer(call -> {
            prompts.add(call.getArgument(0));
            return new ChatResponse(List.of(new Generation(new AssistantMessage("识别结果"))));
        });
        for (String model : List.of("", "vision-test")) {
            var session = vision(chat, true, model, "", "", 1, 5, 1).open();
            assertThat(session.describe(new byte[]{1, 2}, "image/png", "示例")).isEqualTo("识别结果");
            assertThat(session.available()).isFalse();
        }
        assertThat(prompts.getFirst().getOptions() == null || prompts.getFirst().getOptions().getModel() == null).isTrue();
        assertThat(prompts.getLast().getOptions().getModel()).isEqualTo("vision-test");
        assertThat(prompts.getFirst().getUserMessage().getMedia()).hasSize(1);
        assertThat(vision(chat, false, "", "", "", 1, 5, 1).open().available()).isFalse();
        assertThatThrownBy(() -> vision(chat, true, "vision", "https://example.org", "", 2, 20, 1))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void longTablesRepeatHeadersWithGlobalOffsets() {
        String header = "| Name | Value |\n| --- | --- |\n";
        String rows = "| Lamp | 100 |\n| Fuse | 20 |\n| Door | 30 |";
        var transformer = new StructureAwareChunkTransformer(new ChunkingProperties(40, 48, 0));
        var chunks = transformer.apply(List.of(new Document("Intro"),
                new Document(header + rows, Map.of("blockType", "TABLE", "pageNumber", 2))));
        assertThat(chunks).hasSize(4);
        for (int n = 1; n < chunks.size(); n++) {
            var chunk = chunks.get(n);
            assertThat(chunk.getText()).isEqualTo(header + rows.lines().toList().get(n - 1));
            assertThat(chunk.getMetadata()).containsEntry("pageNumber", 2);
            assertThat(chunk.getMetadata().get("charStart")).isEqualTo((int) chunks.get(n - 1).getMetadata().get("charEnd") + 1);
        }
        assertThat(chunks.getLast().getMetadata().get("charEnd")).isEqualTo(6 + header.length() + rows.length());
    }

    @ParameterizedTest
    @ValueSource(strings = {"pdf", "docx"})
    void ingestionRetryReusesVisionAndPersistsMetadata(String extension) throws Exception {
        // 轻量测试没有启动 MyBatis 容器，需初始化 LambdaUpdateWrapper 使用的表映射。
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "test"), DocumentEntity.class);
        byte[] data = extension.equals("pdf") ? pdf(false) : word();
        var entity = new DocumentEntity();
        entity.setId(10L);
        entity.setGroupId(1L);
        entity.setFileName("sample." + extension);
        entity.setFileExt(extension);
        entity.setStorageBucket("bucket");
        entity.setStorageObjectKey("test");
        var mapper = mock(DocumentMapper.class);
        when(mapper.selectByIdAndGroupId(10L, 1L)).thenReturn(entity);
        when(mapper.update(isNull(), any())).thenReturn(1);
        var storage = mock(ObjectStorageService.class);
        when(storage.getObject("bucket", "test")).thenAnswer(inv -> new ByteArrayInputStream(data));
        var chat = mock(ChatModel.class);
        when(chat.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(new AssistantMessage("左灯接线图 F99")))));
        var factory = new DocumentParserFactory(vision(chat, true, "", "", "", 10, 10, 1));
        var chunkMapper = mock(DocumentChunkMapper.class);
        var written = new ArrayList<DocumentChunkEntity>();
        when(chunkMapper.insertBatch(anyList())).thenAnswer(inv -> {
            written.clear();
            written.addAll(inv.getArgument(0));
            for (int n = 0; n < written.size(); n++) written.get(n).setId((long) n + 1);
            return written.size();
        });
        var vectors = mock(VectorIngestionService.class);
        doThrow(new BusinessException("模拟下游故障")).doNothing().when(vectors).ingestChunks(anyList());
        var etl = new EtlDocumentIngestionProcessor(mapper, storage, factory, new TextCleanupTransformer(),
                new StructureAwareChunkTransformer(new ChunkingProperties()),
                new ChunkService(chunkMapper, new ObjectMapper()), vectors);
        RetryTemplate.builder().maxAttempts(2).build().execute(context -> {
            etl.process(10L, 1L);
            return null;
        });
        entity.setStatus("READY");
        when(chunkMapper.selectReadyActiveChunksByDocumentId(1L, 10L)).thenReturn(written);
        var groups = mock(GroupMembershipService.class);
        var preview = new DocumentPreviewService(mapper, groups, storage, factory, chunkMapper);
        assertThat(preview.previewDocument(2L, 1L, 10L).getPreviewText()).contains("F99");
        verify(groups).requireGroupReadable(1L);
        verify(storage).getObject("bucket", "test");
        verify(chat).call(any(Prompt.class));
        verify(vectors, times(2)).ingestChunks(anyList());
        assertThat(written).anySatisfy(chunk -> {
            assertThat(chunk.getChunkText()).contains("F99");
            assertThat(chunk.getMetadataJson()).contains("VISION", "blockIndex",
                    extension.equals("pdf") ? "pageNumber" : "imagePart");
        });
        if (extension.equals("docx")) assertThat(written.getLast().getChunkText()).contains("| 灯泡 | 148 |");
    }

    @Test
    void borderlessTableAndVectorDrawingUseVision() throws IOException {
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            for (int i = 0; i < 2; i++) {
                var page = new PDPage();
                doc.addPage(page);
                try (var pen = new PDPageContentStream(doc, page)) {
                    if (i == 0) {
                        for (int n = 0; n < 4; n++) {
                            line(pen, 60, 730 - 50 * n, "name");
                            line(pen, 300, 730 - 50 * n, "value");
                        }
                    } else {
                        pen.moveTo(10, 30);
                        for (int n = 1; n < 20; n++) pen.lineTo(10 + 20 * n, n % 2 == 0 ? 50 : 100);
                        pen.stroke();
                    }
                }
            }
            doc.save(out);
            var parsed = new PdfDocumentParser().parse(new ByteArrayInputStream(out.toByteArray()),
                    new VisionSession((bytes, mime, context) -> "解析成功", 2));
            assertThat(parsed.blocks()).extracting(block -> block.metadata().get("pageType")).containsExactly("TABLE", "COMPLEX");
        }
    }

    @Test
    void scanCannotDisappearIfBudgetExhausted() throws Exception {
        var session = new VisionSession((data, type, prompt) -> "已读取", 1);
        session.describe(new byte[]{1}, "image/png", "");
        assertThatThrownBy(() -> new PdfDocumentParser().parse(new ByteArrayInputStream(pdf(true)), session))
                .isInstanceOf(VisionSession.UnreadableDocument.class).hasMessageContaining("max-images");
    }

    @Test
    void explicitProviderUsesOwnEndpointAndModel() throws Exception {
        // 用本机 HTTP 服务验证配置的实际请求体和凭据隔离，不需要第二家厂商的密钥。
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        var captured = new java.util.concurrent.atomic.AtomicReference<String>();
        server.createContext("/v1/chat/completions", exchange -> {
            try (exchange) {
                captured.set(exchange.getRequestHeaders().getFirst("Authorization") + "\n"
                        + new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                byte[] bytes = """
                        {"id":"test","object":"chat.completion","created":1,"model":"vl-doc",
                         "choices":[{"index":0,"message":{"role":"assistant","content":"example"},"finish_reason":"stop"}]}
                        """.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var chat = mock(ChatModel.class);
            var dedicated = vision(chat, true, "vl-doc",
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/v1", "test-only", 1, 10, 1);
            assertThat(dedicated.open().describe(new byte[]{1, 2}, "image/png", "context")).isEqualTo("example");
            assertThat(captured.get()).contains("Bearer test-only", "vl-doc", "data:image/png;base64,");
            verifyNoInteractions(chat);
        } finally {
            server.stop(0);
        }
    }

    // 显式配置测试密钥才调用真实视觉服务，普通构建全程离线。
    @Test
    @EnabledIfEnvironmentVariable(named = "ARGUS_TEST_VISION_KEY", matches = ".+")
    void liveWordPdfAndScan() throws Exception {
        // 与实际部署相同，复用已有对话模型，专用视觉模型三个参数均留空。
        var chat = OpenAiChatModel.builder()
                .openAiApi(OpenAiApi.builder().baseUrl(System.getenv("ARGUS_TEST_VISION_URL"))
                        .apiKey(System.getenv("ARGUS_TEST_VISION_KEY")).build())
                .defaultOptions(OpenAiChatOptions.builder().model(System.getenv("ARGUS_TEST_VISION_MODEL")).build())
                .retryTemplate(RetryTemplate.builder().maxAttempts(1).build()).build();
        var vision = vision(chat, true, "", "", "", 5, 90, 1);
        var wordBlocks = new DocxDocumentParser().parse(new ByteArrayInputStream(word()), vision.open()).blocks();
        var pdfBlocks = new PdfDocumentParser().parse(new ByteArrayInputStream(pdf(false)), vision.open()).blocks();
        var scanBlocks = new PdfDocumentParser().parse(new ByteArrayInputStream(pdf(true)), vision.open()).blocks();
        assertThat(wordBlocks).anySatisfy(block -> {
            assertThat(block.type()).isEqualTo(ParsedDocument.Type.IMAGE);
            assertThat(block.text()).contains("F37", "12");
        });
        assertThat(wordBlocks.getLast().text()).contains("148", "22");
        assertThat(pdfBlocks).anyMatch(block -> block.text().contains("F62"));
        assertThat(pdfBlocks).anySatisfy(block -> {
            assertThat(block.type()).isEqualTo(ParsedDocument.Type.TABLE);
            assertThat(block.text()).contains("175", "36");
        });
        assertThat(scanBlocks.getFirst().metadata()).containsEntry("pageType", "SCANNED");
        assertThat(scanBlocks.getFirst().text()).contains("F83", "12");
    }
}
