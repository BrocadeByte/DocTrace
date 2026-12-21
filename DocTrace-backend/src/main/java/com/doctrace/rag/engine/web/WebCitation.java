package com.doctrace.rag.engine.web;

/** 历史记录只保留可核对的来源，正文与检索词不入库。 */
public record WebCitation(String sourceId, String title, String url, String domain) {}
