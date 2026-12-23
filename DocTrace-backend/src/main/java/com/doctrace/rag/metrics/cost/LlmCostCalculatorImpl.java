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
        var rate = pricing.getOrDefault(modelName, pricing.get("*"));
        return charge(rate.input(), promptTokens).add(charge(rate.output(), completionTokens));
    }

    private BigDecimal charge(BigDecimal price, int count) {
        return price.multiply(BigDecimal.valueOf(count)).movePointLeft(3).setScale(6, RoundingMode.HALF_UP);
    }
}
