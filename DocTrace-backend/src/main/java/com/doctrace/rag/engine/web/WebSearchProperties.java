package com.doctrace.rag.engine.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/** 共用部署配置。密钥不参与日志、工具参数或模型上下文。 */
@Component
@ConfigurationProperties("web-search")
@Validated
@Getter @Setter
public class WebSearchProperties {
    private boolean enabled;
    private String provider;
    @Valid private final Youcom youcom = new Youcom();
    @Min(1) @Max(50) private int topK = 10;
    @Min(1) @Max(10) private int maxQueries = 3;
    @Min(1) @Max(20) private int maxSearchRequests = 5;
    @Min(1) @Max(20) private int maxFetchCalls = 5;
    @Min(1) @Max(50000) private int maxContentLength = 12000;
    @Min(1) @Max(100000) private int maxTotalContentLength = 30000;
    @Min(1) @Max(60) private int timeoutSeconds = 10;
    @Min(1) @Max(10) private int maxConcurrency = 3;
    @Min(1) @Max(100) private int globalConcurrency = 12;

    @Getter @Setter
    public static class Youcom {
        private String searchUrl;
        private String fetchUrl;
        private String apiKey;
    }
}
