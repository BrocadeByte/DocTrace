package com.doctrace.rag.ingestion.service.pipeline.parser;

import java.io.InputStream;

/** 文档解析器只负责按原始顺序提取内容块，切片和索引交给下游处理。 */
public interface DocumentParser {
    boolean supports(String extension);

    ParsedDocument parse(InputStream inputStream, VisionSession vision);

    /** 预览和离线调用只做本地提取，不发起付费请求。 */
    default ParsedDocument parse(InputStream inputStream) {
        return parse(inputStream, VisionSession.local());
    }
}
