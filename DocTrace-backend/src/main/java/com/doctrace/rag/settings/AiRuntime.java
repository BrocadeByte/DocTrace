package com.doctrace.rag.settings;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.engine.web.WebSearchProvider;
import com.doctrace.rag.ingestion.service.pipeline.parser.DocumentVision;
import com.doctrace.rag.metrics.cost.LlmCostCalculator;
import com.doctrace.rag.metrics.cost.LlmCostCalculatorImpl;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static com.doctrace.rag.settings.AiSettings.*;
import static com.doctrace.rag.settings.AiSettings.Section.*;

/** 单实例运行时。一次请求持有同一个不可变快照，保存事务提交后一次发布。 */
@Service
public class AiRuntime implements ChatModel {
    public record Snapshot(Map<Section, Entry> entries, String model, ChatModel chat, DocumentVision vision,
                           WebSearchProvider web, LlmCostCalculator prices) {
        public <T> Flux<T> pin(Flux<T> stream) {
            return stream.contextWrite(ctx -> ctx.put(Snapshot.class, this));
        }
    }

    private final ServiceClients clients;
    private final AiSettingsStore store;
    private final AtomicReference<Snapshot> active = new AtomicReference<>();
    private final ThreadLocal<Snapshot> bound = new ThreadLocal<>();

    public AiRuntime(ServiceClients clients, AiSettingsStore store) {
        this.clients = clients;
        this.store = store;
        active.set(build(store.load(), null, null));
    }

    public Snapshot current() {
        Snapshot local = bound.get();
        return local != null ? local : active.get();
    }

    public <T> T using(Snapshot snapshot, Supplier<T> action) {
        Snapshot previous = bound.get();
        bound.set(snapshot);
        try { return action.get(); }
        finally { if (previous == null) bound.remove(); else bound.set(previous); }
    }

    public void requireChat(Snapshot snapshot) {
        check(resolve(snapshot.entries(), CHAT).hasKey(), "请联系系统管理员在 AI 服务中配置对话模型");
    }

    @Override public ChatOptions getDefaultOptions() { return ChatOptions.builder().build(); }
    @Override public ChatResponse call(Prompt prompt) { return current().chat().call(prompt); }
    @Override public Flux<ChatResponse> stream(Prompt prompt) {
        var fallback = current();
        return Flux.deferContextual(ctx -> ctx.getOrDefault(Snapshot.class, fallback).chat().stream(prompt));
    }

    private Spec resolve(Map<Section, Entry> entries, Section section) {
        var entry = entries.get(section);
        return entry == null || entry.value() == null ? clients.defaults.get(section) : entry.value();
    }

    private Snapshot build(Map<Section, Entry> entries, Snapshot old, Section changed) {
        var chat = resolve(entries, CHAT);
        var model = old == null || changed == CHAT ? clients.chat(chat, false) : old.chat();
        var vision = resolve(entries, VISION);
        var parser = old == null || changed == VISION || (changed == CHAT && "reuse".equals(vision.provider()))
                ? clients.vision(vision, model, false) : old.vision();
        var web = resolve(entries, WEB);
        var search = old == null || changed == WEB ? (web.enabled() ? clients.web(web) : null) : old.web();
        return new Snapshot(Map.copyOf(entries), chat.model(), model, parser,
                search != null && search.available() ? search : null, new LlmCostCalculatorImpl(resolve(entries, PRICING).rates()));
    }

    public Response view() {
        var entries = active.get().entries();
        var views = new EnumMap<Section, View>(Section.class);
        for (var section : Section.values()) {
            var entry = entries.getOrDefault(section, new Entry(0, null));
            var value = resolve(entries, section);
            views.put(section, new View(entry.revision(), entry.value() != null, value.hasKey(), value.masked()));
        }
        return new Response(store.writable(), views);
    }

    // 部分服务拒绝极小图片。仅使用内置的测试图，不发送用户资料。
    private static byte[] testImage() {
        var image = new java.awt.image.BufferedImage(128, 80, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(java.awt.Color.WHITE);
            graphics.fillRect(0, 0, 128, 80);
            graphics.setColor(java.awt.Color.BLACK);
            graphics.setStroke(new java.awt.BasicStroke(6));
            graphics.drawOval(21, 18, 34, 44);
            graphics.drawLine(73, 16, 73, 64);
            graphics.drawLine(74, 40, 102, 16);
            graphics.drawLine(74, 40, 102, 64);
        } finally { graphics.dispose(); }
        var bytes = new java.io.ByteArrayOutputStream();
        try { javax.imageio.ImageIO.write(image, "png", bytes); }
        catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
        return bytes.toByteArray();
    }

    private void probe(Section section, Spec value, Snapshot snapshot) {
        if (section == PRICING || !value.enabled()) return;
        try {
            switch (section) {
                case CHAT -> {
                    String reply = clients.chat(value, true).call("Reply with OK.");
                    check(reply != null && !reply.isBlank(), "模型未返回内容");
                }
                case WEB -> {
                    var service = clients.web(value);
                    service.search("example.com", 1);
                    service.fetch("https://example.com/");
                }
                case VISION -> {
                    ChatModel chat = "reuse".equals(value.provider()) ?
                            clients.chat(resolve(snapshot.entries(), CHAT),true) : snapshot.chat();
                    String reply = clients.vision(value,chat,true).open().describe(testImage(),"image/png","请读取测试图片上的文字");
                    check(reply != null && !reply.isBlank(), "视觉模型无响应");
                }
                default -> throw new IllegalArgumentException();
            }
        } catch (RuntimeException ex) {
            throw new BusinessException("连接测试失败，请检查地址、密钥、模型能力和额度。原配置未变。");
        }
    }

    public Response change(Section section, Request request, long actor, Action action) {
        boolean test = action == Action.TEST;
        boolean reset = action == Action.RESET;
        var before = active.get();
        var old = before.entries().getOrDefault(section, new Entry(0, null));
        check(request != null && request.revision() == old.revision(), "配置已更新，请刷新页面");
        check(store.writable(), "请先设置部署密钥 DOCTRACE_CONFIG_KEY");
        var spec = reset ? null : clients.validate(section, request.config(), resolve(before.entries(), section));
        if (!reset) {
            check(!test || section != PRICING && spec.enabled(), "请先启用服务");
            probe(section, spec, before);
        }
        if (test) return view();
        synchronized (this) {
            check(active.get() == before, "测试期间配置发生变化，请刷新页面");
            var next = new Entry(old.revision() + 1, spec);
            var entries = new EnumMap<Section, Entry>(Section.class);
            entries.putAll(before.entries());
            entries.put(section, next);
            Snapshot candidate;
            try { candidate = build(entries, before, section); }
            catch (RuntimeException ex) { throw new BusinessException("无法创建客户端，原配置未变"); }
            store.write(section, next, actor);
            active.set(candidate);
            return view();
        }
    }
}
