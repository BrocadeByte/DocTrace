package com.doctrace.rag.metrics.cost;

import com.doctrace.rag.settings.AiSettings.Rate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 人民币 / 千 Token。每次发布生成新的只读费率表。 */
public class LlmCostCalculatorImpl implements LlmCostCalculator {
    private final Map<String, Rate> pricing;

    public LlmCostCalculatorImpl(List<Rate> rates) {
        pricing = rates.stream().collect(Collectors.toUnmodifiableMap(Rate::model, Function.identity()));
    }

    @Override
    public BigDecimal calculate(String modelName, int promptTokens, int completionTokens) {
        return calculate(modelName, promptTokens, completionTokens, null);
    }

    @Override
    public BigDecimal calculate(String modelName, int promptTokens, int completionTokens, Integer cached) {
        var rate = pricing.getOrDefault(modelName, pricing.get("*"));
        int hits = cached == null || rate.cachedInput() == null ? 0 : Math.clamp(cached, 0, promptTokens);
        var amount = rate.input().multiply(BigDecimal.valueOf(promptTokens - hits))
                .add(rate.output().multiply(BigDecimal.valueOf(completionTokens)));
        if (hits > 0) amount = amount.add(rate.cachedInput().multiply(BigDecimal.valueOf(hits)));
        return amount.movePointLeft(3).setScale(6, RoundingMode.HALF_UP);
    }
}
