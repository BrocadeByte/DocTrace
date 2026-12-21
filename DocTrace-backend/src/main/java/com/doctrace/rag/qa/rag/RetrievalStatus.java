package com.doctrace.rag.qa.rag;

/** 检索结果与证据充分度分开判断，降级时也可以有足够的证据。 */
public enum RetrievalStatus {
    SUCCESS(""),
    PARTIAL_SUCCESS("部分检索服务暂不可用，以下回答仅基于已获取的证据。"),
    EMPTY_KNOWLEDGE_BASE("当前知识库暂无可检索文档，请先上传文档或等待文档解析完成。"),
    NO_MATCH("当前知识库未找到相关内容。"),
    PARTIAL_NO_MATCH("部分检索服务暂不可用，其余通道未找到相关内容，请稍后再试。"),
    RETRIEVAL_FAILED("知识库检索服务暂时不可用，请稍后重试。");

    private final String message;

    RetrievalStatus(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }

    public String notice() {
        return this == PARTIAL_SUCCESS ? message + "\n\n" : "";
    }
}
