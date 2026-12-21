package com.doctrace.rag.ingestion.service.pipeline.parser;

import com.doctrace.rag.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;

/** 每份文档独立计数。失败后允许保留可读的本地正文，纯图片文件则明确提示原因。 */
@Slf4j
public final class VisionSession {
    @FunctionalInterface
    public interface Reader {
        String read(byte[] image, String mimeType, String context) throws IOException, InterruptedException;
    }

    private final Reader reader;
    private int remaining;
    private boolean unavailable;
    private String reason;
    private int missed;
    private boolean limitReached;

    /** 防止无文字的扫描页在超出预算后静默丢失，错误会传递给文档处理状态。 */
    public void missing(boolean required) {
        if (reader == null) return;
        missed++;
        if (remaining == 0 && !unavailable) limitReached = true;
        if (required) {
            throw new UnreadableDocument(limitReached
                    ? "存在未解析的扫描页，请调高 document.vision.max-images 或拆分文档"
                    : "扫描页没有可用文字，" + reason);
        }
    }

    public static final class UnreadableDocument extends BusinessException {
        public UnreadableDocument(String reason) {
            super(reason);
        }
    }

    public VisionSession(Reader reader, int limit) {
        this.reader = reader;
        remaining = limit;
        reason = reader == null ? "未启用文档视觉解析" : "未提取到可用文字";
    }

    public static VisionSession local() {
        return new VisionSession(null, 0);
    }

    public boolean available() {
        return reader != null && !unavailable && remaining > 0;
    }

    public String describe(byte[] image, String mimeType, String context) {
        if (!available()) return "";
        remaining--;
        try {
            String text = reader.read(image, mimeType, context);
            if (text != null && !text.isBlank()) return text.strip();
            reason = "视觉模型未返回有效文字";
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException("文档视觉解析已中断");
        } catch (IOException | BusinessException ex) {
            // 不记录服务商的响应体、密钥、原始文档或图片。
            log.warn("视觉解析不可用，后续内容仅做本地提取，错误类型={}", ex.getClass().getSimpleName());
            reason = "视觉服务不可用，请检查模型配置或稍后重试";
            unavailable = true;
        }
        return "";
    }

    public ParsedDocument finish(ParsedDocument document) {
        if (document.blocks().isEmpty()) {
            throw new UnreadableDocument("文档没有可检索内容，" + reason);
        }
        if (missed > 0) {
            log.warn("文档有 {} 处视觉内容未识别，保留可读的本地内容，达到数量限制={}", missed, limitReached);
        }
        return document;
    }
}
