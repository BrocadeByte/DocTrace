package com.doctrace.rag.settings;

import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatModel;
import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.engine.web.WebSearchProperties;
import com.doctrace.rag.engine.web.WebUrlValidator;
import com.doctrace.rag.engine.youcom.YoucomSearchService;
import com.doctrace.rag.ingestion.service.pipeline.parser.DocumentVision;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.core.env.Environment;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;

import static com.doctrace.rag.settings.AiSettings.*;

@Component
public class ServiceClients {
    final Map<Section, Spec> defaults;
    private final Set<String> trusted;
    private final ObjectMapper json;
    private final int webTimeout, visionLimit, visionTimeout;
    private final Semaphore visionSlots;
    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10)).build();

    public ServiceClients(Environment env, WebSearchProperties web, ObjectMapper json) {
        this.json = json;
        defaults = AiSettings.defaults(env, web);
        webTimeout = web.getTimeoutSeconds();
        visionLimit = env.getProperty("document.vision.max-images", Integer.class, 50);
        visionTimeout = env.getProperty("document.vision.timeout-seconds", Integer.class, 60);
        int concurrency = env.getProperty("document.vision.max-concurrency", Integer.class, 2);
        check(visionLimit > 0 && visionTimeout > 0 && concurrency > 0, "视觉解析数量、超时和并发上限必须为正数");
        visionSlots = new Semaphore(concurrency, true);
        trusted = new HashSet<>();
        for (String origin : env.getProperty("DOCTRACE_TRUSTED_AI_ORIGINS","").split(","))
            if (!origin.isBlank()) trusted.add(origin.strip().replaceFirst("/+$",""));
    }

    private void endpoint(String url, Section section) {
        URI uri;
        try { uri = URI.create(url); }
        catch (IllegalArgumentException ex) { throw new BusinessException("接口地址格式不正确"); }
        check(url.length() <= 512 && uri.getHost()!=null && uri.getRawUserInfo()==null &&
                uri.getQuery()==null && uri.getFragment()==null &&
                uri.getRawPath().matches("[a-zA-Z0-9./_~-]*") && uri.normalize().equals(uri) &&
                ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())), "请填写完整接口地址，不含凭据、查询参数或片段");
        Spec original = defaults.get(section);
        if (url.equals(original.url()) || url.equals(original.fetchUrl()) ||
                trusted.contains(uri.getScheme()+"://"+uri.getRawAuthority())) return;
        check("https".equals(uri.getScheme()) && WebUrlValidator.isPublic(url),
                "请使用公网 HTTPS 地址。内网服务需由部署者配置可信来源");
    }

    Spec validate(Section section, Spec next, Spec old) {
        check(next != null, "配置不能为空");
        if (section == Section.PRICING) return prices(next.rates());
        if ((section == Section.WEB || section == Section.VISION) && !next.enabled())
            return new Spec(old.provider(), old.url(), old.model(), null, false, old.fetchUrl(), old.key(), List.of());
        String provider = clean(next.provider()), model = clean(next.model());
        String url = clean(next.url()), fetch = "", key = clean(next.key());
        Double temp = null;
        if (section == Section.CHAT) {
            check(Set.of("openai","dashscope").contains(provider), "不支持该对话服务");
            temp = next.temperature();
            check(temp == null || (temp >= 0 && temp <= 2), "Temperature 范围为 0 到 2");
        } else if (section == Section.WEB) {
            provider = "youcom";
            fetch = clean(next.fetchUrl());
            model = "";
        } else {
            check(Set.of("openai","reuse").contains(provider), "不支持该视觉服务");
        }
        check(model.length() <= 64 && model.chars().noneMatch(Character::isISOControl), "模型名称最多 64 位");
        if ("reuse".equals(provider)) return new Spec("reuse", "", model, null, true, "", "", List.of());
        boolean same = url.equals(old.url()) && provider.equals(old.provider()) && fetch.equals(clean(old.fetchUrl()));
        if (key.isEmpty() && same) key = clean(old.key());
        check(!key.isBlank(), same ? "请填写 API Key" : "更换接口或供应商后请重新输入 API Key");
        check(key.length() <= 4096 && key.chars().allMatch(c -> c > 32 && c < 127), "API Key 格式不正确");
        endpoint(url, section);
        if (section == Section.WEB) endpoint(fetch, section);
        check(section == Section.WEB || !model.isBlank(), "请填写模型名称");
        return new Spec(provider, url, model, temp, true, fetch, key, List.of());
    }

    ChatModel chat(Spec s, boolean probe) {
        if (!s.hasKey()) return prompt -> { throw new BusinessException("请先联系管理员配置对话模型"); };
        var requestFactory = new JdkClientHttpRequestFactory(http);
        requestFactory.setReadTimeout(Duration.ofSeconds(probe ? 20 : 300));
        var rest = RestClient.builder().requestFactory(requestFactory);
        var web = WebClient.builder().clientConnector(new JdkClientHttpConnector(http));
        var retry = RetryTemplate.builder().maxAttempts(probe ? 1 : 2).build();
        if ("dashscope".equals(s.provider())) {
            var api = DashScopeApi.builder().baseUrl(s.url()).apiKey(s.key())
                    .restClientBuilder(rest).webClientBuilder(web).build();
            var options = DashScopeChatOptions.builder().model(s.model());
            if (s.temperature()!=null) options.temperature(s.temperature());
            return DashScopeChatModel.builder().dashScopeApi(api).defaultOptions(options.build())
                    .retryTemplate(retry).build();
        }
        String endpoint = s.url().strip().replaceFirst("/+$", "").replaceFirst("/v1$", "");
        web.filter(com.doctrace.rag.metrics.StreamTiming.observe(json));
        var api = OpenAiApi.builder().baseUrl(endpoint).apiKey(s.key())
                .restClientBuilder(rest).webClientBuilder(web).build();
        var options = OpenAiChatOptions.builder().model(s.model()).streamUsage(true);
        if (s.temperature()!=null) options.temperature(s.temperature());
        return OpenAiChatModel.builder().openAiApi(api).defaultOptions(options.build()).retryTemplate(retry).build();
    }

    public DocumentVision vision(Spec s, ChatModel chat, boolean probe) {
        boolean dedicated = s.enabled() && "openai".equals(s.provider());
        if (dedicated) check(s.hasKey() && !clean(s.url()).isBlank() && !clean(s.model()).isBlank(), "请完善视觉模型配置");
        return new DocumentVision(dedicated ? chat(s,probe) : chat, s.enabled(), dedicated ? "" : s.model(),
                visionLimit, probe ? 20 : visionTimeout, visionSlots);
    }

    YoucomSearchService web(Spec s) {
        var props = new WebSearchProperties();
        props.setTimeoutSeconds(webTimeout);
        props.getYoucom().setApiKey(s.key());
        props.getYoucom().setFetchUrl(s.fetchUrl());
        props.getYoucom().setSearchUrl(s.url());
        return new YoucomSearchService(props,json);
    }
}
