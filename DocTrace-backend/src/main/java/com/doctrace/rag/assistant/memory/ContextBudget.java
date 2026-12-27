package com.doctrace.rag.assistant.memory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public record ContextBudget(
        @Value("${assistant.context.window:131072}") int window,
        @Value("${assistant.context.output-reserve:16384}") int output,
        @Value("${assistant.context.headroom:8192}") int headroom,
        @Value("${assistant.context.threshold-ratio:0.8}") double ratio,
        @Value("${assistant.context.max-tokens:48000}") int maxTokens,
        @Value("${assistant.context.retain-tokens:12000}") int retain,
        @Value("${assistant.context.summary-tokens:3000}") int summary) {

    public ContextBudget {
        if (window <= 0 || output <= 0 || headroom < 0 || maxTokens <= 0 || retain < 0 || summary <= 0)
            throw new IllegalArgumentException("窗口、输出、压缩上限和摘要须为正整数，安全余量和保留量不能为负");
        if (!(ratio > 0 && ratio <= 1))
            throw new IllegalArgumentException("窗口使用比例须大于 0 且不超过 100%");
        if (Math.min(maxTokens, Math.min((int) (window * ratio), (long) window - output - headroom))
                <= (long) retain + summary)
            throw new IllegalArgumentException("实际压缩阈值须大于近期历史保留量与摘要上限之和");
    }

    int limit(int outputTokens) {
        long room = (long) window - Math.max(output, outputTokens) - headroom;
        return (int) Math.max(0, Math.min(Math.min(maxTokens, (int) (window * ratio)), room));
    }
}
