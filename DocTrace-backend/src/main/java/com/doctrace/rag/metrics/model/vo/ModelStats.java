package com.doctrace.rag.metrics.model.vo;

import lombok.Data;
import java.math.BigDecimal;
import java.util.List;

/** 仅按有模型明细的请求汇总。缺少相应样本时，速率、延迟、缓存及推理量均为空。 */
@Data
public class ModelStats {
    private long requests;
    private long legacyRequests;
    private long estimatedTokens;
    private long calls;
    private long missingUsage;
    private long inputTokens;
    private long outputTokens;
    private long totalTokens;
    private Long reasoningTokens;
    private Long cachedTokens;
    private Long cacheInputTokens;
    private BigDecimal cacheRate;
    private BigDecimal successRate;
    private BigDecimal firstTokenMs;
    private BigDecimal p95FirstTokenMs;
    private BigDecimal firstTextMs;
    private BigDecimal firstReplyMs;
    private BigDecimal durationMs;
    private BigDecimal p95DurationMs;
    private BigDecimal tokensPerSecond;
    private long timedCalls;
    private long speedSamples;
    private long summaryCalls;
    private long toolCalls;
    private long compactions;
    private long beforeTokens;
    private long afterTokens;
    private List<Recent> recent;

    @Data
    public static class Recent {
        private Long requestId;
        private String createdAt;
        private String module;
        private String model;
        private String kind;
        private String status;
        private String finishReason;
        private Integer inputTokens;
        private Integer outputTokens;
        private Integer cachedTokens;
        private Integer reasoningTokens;
        private BigDecimal firstTokenMs;
        private BigDecimal firstTextMs;
        private BigDecimal durationMs;
        private BigDecimal tokensPerSecond;
        private BigDecimal cost;
    }
}
