package com.doctrace.rag.engine.web;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.engine.web.WebSearchProvider.Failure;
import com.doctrace.rag.settings.AiRuntime;
import org.springframework.stereotype.Service;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Service
public class WebSearchService {
    private final WebSearchProperties settings;
    private final Supplier<WebSearchProvider> provider;
    private final Semaphore global;

    @org.springframework.beans.factory.annotation.Autowired
    public WebSearchService(WebSearchProperties settings, AiRuntime runtime) {
        this(settings, () -> runtime.current().web());
    }

    WebSearchService(WebSearchProperties settings, Supplier<WebSearchProvider> provider) {
        this.settings = settings;
        this.provider = provider;
        this.global = new Semaphore(settings.getGlobalConcurrency(), true);
    }

    public boolean available() {
        return provider.get() != null;
    }

    public WebTools newRound(String input, Consumer<String> progress) {
        WebSearchProvider selected = provider.get();
        if (selected == null) throw new BusinessException("联网服务不可用，请关闭联网或检查服务端配置");
        return new WebTools(this, selected, settings, input, progress);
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
