package com.doctrace.rag.metrics.model.vo;

import lombok.Data;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

/** 同一请求内的序号取自已保存的调用数组。没有调用明细的请求不占用序号。 */
@Getter
@Setter
public class CallLogVO extends ModelStats.Recent {
    private Long userId;
    private String userCode;
    private String username;
    private String displayName;
    private String groupName;
    private String sessionId;
    private Integer sequence;
    private Integer totalTokens;
    private boolean estimated;
    private boolean requestSuccess;
    private Integer requestTokens;
    private BigDecimal requestCost;

    @Data
    public static class Summary {
        private long rows;
        private long requests;
        private long calls;
        private long tokens;
        private long missingUsage;
        private BigDecimal cost;
    }

    public record Page(Summary summary, List<CallLogVO> items) {}
}
