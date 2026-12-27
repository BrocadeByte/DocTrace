package com.doctrace.rag.settings;

import com.doctrace.rag.assistant.memory.ContextBudget;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.engine.web.WebSearchProperties;
import org.springframework.core.env.Environment;

import java.math.BigDecimal;
import java.util.*;

/** 不包含任何向量模型设置。管理接口仅返回脱敏后的 View。 */
public final class AiSettings {
    private AiSettings() {}
    public enum Section { CHAT, WEB, VISION, PRICING, CONTEXT }
    public enum Action { TEST, SAVE, RESET }
    public record Rate(String model, BigDecimal input, BigDecimal output, BigDecimal cachedInput) {
        public Rate(String model, BigDecimal input, BigDecimal output) { this(model, input, output, null); }
    }
    public sealed interface Config permits Spec, ContextSpec {}
    public record ContextSpec(Integer window, Integer outputReserve, Integer headroom, Double thresholdRatio,
                              Integer maxTokens, Integer retainTokens, Integer summaryTokens) implements Config {
        static ContextSpec of(ContextBudget budget) {
            return new ContextSpec(budget.window(), budget.output(), budget.headroom(), budget.ratio(),
                    budget.maxTokens(), budget.retain(), budget.summary());
        }

        ContextBudget budget() {
            check(window != null && outputReserve != null && headroom != null && thresholdRatio != null
                    && maxTokens != null && retainTokens != null && summaryTokens != null, "请完整填写上下文参数");
            try {
                return new ContextBudget(window, outputReserve, headroom, thresholdRatio, maxTokens, retainTokens, summaryTokens);
            } catch (IllegalArgumentException ex) {
                throw new BusinessException(ex.getMessage());
            }
        }
    }
    public record Spec(String provider, String url, String model, Double temperature, boolean enabled,
                       String fetchUrl, String key, List<Rate> rates) implements Config {
        @Override public String toString() { return "Spec[redacted]"; }
        boolean hasKey() { return key != null && !key.isBlank(); }
        Spec masked() { return new Spec(provider, url, model, temperature, enabled, fetchUrl, null, rates); }
    }
    public record Entry(long revision, Config value) {}
    public record View(long revision, boolean overridden, boolean hasKey, Config config) {}
    public record Request(long revision, Spec config, Integer modelWindow) {}
    public record ContextRequest(long revision, ContextSpec config, Long chatRevision) {}
    public record Response(boolean writable, Map<Section, View> sections) {}

    private static Rate rate(String name, String input, String output) {
        return new Rate(name, new BigDecimal(input), new BigDecimal(output));
    }
    static Map<Section, Spec> defaults(Environment env, WebSearchProperties search) {
        String provider = env.getProperty("spring.ai.model.chat", "openai");
        boolean dash = "dashscope".equals(provider);
        String prefix = dash ? "spring.ai.dashscope." : "spring.ai.openai.chat.";
        String options = dash ? "spring.ai.dashscope.chat.options." : "spring.ai.openai.chat.options.";
        var web = search.getYoucom();
        String visionUrl = env.getProperty("document.vision.base-url", "");
        String visionKey = env.getProperty("document.vision.api-key", "");
        return Map.of(
            Section.CHAT, new Spec(provider, env.getProperty(prefix+"base-url",
                    dash ? "https://dashscope.aliyuncs.com" : "https://api.openai.com"),
                    env.getProperty(options+"model", "qwen-plus"), env.getProperty(options+"temperature", Double.class),
                    true, "", env.getProperty(prefix+"api-key",""), List.of()),
            Section.WEB, new Spec("youcom", web.getSearchUrl(), "", null, search.isEnabled() && "youcom".equals(search.getProvider()),
                    web.getFetchUrl(), web.getApiKey(), List.of()),
            Section.VISION, new Spec(visionUrl.isBlank() && visionKey.isBlank() ? "reuse" : "openai", visionUrl,
                    env.getProperty("document.vision.model",""), null,
                    env.getProperty("document.vision.enabled", Boolean.class, false), "", visionKey, List.of()),
            Section.PRICING, new Spec("", "", "", null, true, "", "", List.of(
                    rate("*","0.0008","0.002"), rate("qwen-plus","0.0008","0.002"),
                    rate("qwen-turbo","0.0003","0.0006"), rate("qwen-max","0.002","0.006")))
        );
    }

    static String clean(String s) { return s == null ? "" : s.strip(); }
    static void check(boolean condition, String message) {
        if (!condition) throw new BusinessException(message);
    }
    static Spec prices(List<Rate> rows) {
        check(rows != null && !rows.isEmpty() && rows.size() <= 100, "请设置 1 到 100 条费率");
        var names = new HashSet<String>();
        for (var row : rows) {
            check(row != null && row.model() != null && !row.model().isBlank() && row.model().length() <= 64
                    && row.model().equals(row.model().strip()) && names.add(row.model()), "费率模型名为空、过长或重复");
            for (var price : new BigDecimal[]{row.input(), row.output(), row.cachedInput() == null ? row.input() : row.cachedInput()})
                check(price != null && price.signum() >= 0 && price.scale() <= 8 && price.scale() >= -4
                        && price.compareTo(BigDecimal.valueOf(10000)) <= 0, "费率需在 0 到 10000 之间，最多 8 位小数");
        }
        check(names.contains("*"), "请保留默认费率");
        return new Spec("", "", "", null, true, "", "", List.copyOf(rows));
    }
}
