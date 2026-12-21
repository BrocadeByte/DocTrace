package com.doctrace.rag.engine.web;

import java.util.List;

public interface WebSearchProvider {
    record Page(String title, String url, String text, String publishedAt) {}
    String provider();
    boolean available();
    List<Page> search(String query, int topK);
    Page fetch(String url);

    // 向上层只传播分类，避免将供应商响应、请求头或地址中的隐私信息回传给模型。
    class Failure extends RuntimeException {
        public final boolean stop;
        public Failure(String message, boolean stop) {
            super(message);
            this.stop = stop;
        }
    }
}
