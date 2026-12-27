package com.doctrace.rag.assistant.model.vo.tool;

import java.util.List;

public record KnowledgeBaseSearchToolResponse(
        /**
         * 是否检索到有效证据
         */
        boolean found,
        /**
         * 结果原因码，当未找到时提供具体原因标识
         */
        String reasonCode,
        /**
         * 结果原因描述，当未找到时提供具体原因说明
         */
        String reasonMessage,
        /**
         * 证据级别标识
         */
        String evidenceLevel,
        /**
         * 证据指导说明，指引 LLM 如何使用检索到的证据
         */
        String evidenceGuidance,
        /**
         * 检索到的证据片段列表
         */
        List<Evidence> evidences
) {
    public KnowledgeBaseSearchToolResponse {
        evidences = List.copyOf(evidences);
    }

    /** 模型只接收轮内编号、文件名和原文。真实定位信息始终来自服务器。 */
    public record Evidence(String evidenceId, String fileName, String snippet,
                           @com.fasterxml.jackson.annotation.JsonIgnore Long documentId,
                           @com.fasterxml.jackson.annotation.JsonIgnore Long chunkId,
                           @com.fasterxml.jackson.annotation.JsonIgnore Integer chunkIndex,
                           @com.fasterxml.jackson.annotation.JsonIgnore double score) {}
}
