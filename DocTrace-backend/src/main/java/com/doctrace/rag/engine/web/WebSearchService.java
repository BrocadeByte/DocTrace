package com.doctrace.rag.engine.web;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.engine.web.WebSearchProvider.Failure;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Service
public class WebSearchService {
    private final WebSearchProperties settings;
    private final WebSearchProvider provider;
    private final Semaphore global;

    public WebSearchService(WebSearchProperties settings, List<WebSearchProvider> providers) {
        this.settings = settings;
        this.provider = providers.stream().filter(p -> p.provider().equals(settings.getProvider()))
                .findFirst().orElse(null);
        this.global = new Semaphore(settings.getGlobalConcurrency(), true);
    }

    public boolean available() {
        return settings.isEnabled() && provider != null && provider.available();
    }

    public WebTools newRound(String input, Consumer<String> progress) {
        if (!available()) throw new BusinessException("联网服务不可用，请关闭联网或检查服务端配置");
        return new WebTools(this, provider, settings, input, progress);
    }

    // 单轮和全局限流分开。只在后台线程占用许可，异常与取消都要释放。
    <T> T limited(Semaphore local, Supplier<T> action) {
        try {
            local.acquire();
            try {
                if (!global.tryAcquire(settings.getTimeoutSeconds(), TimeUnit.SECONDS))
                    throw new Failure("联网服务繁忙", false);
                try { return action.get(); }
                finally { global.release(); }
            } finally { local.release(); }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new Failure("联网请求已取消", true);
        }
    }
}
