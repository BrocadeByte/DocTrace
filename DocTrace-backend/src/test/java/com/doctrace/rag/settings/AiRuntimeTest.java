package com.doctrace.rag.settings;

import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.engine.web.WebSearchProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static com.doctrace.rag.settings.AiSettings.*;
import static com.doctrace.rag.settings.AiSettings.Section.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiRuntimeTest {
    private final ObjectMapper json = new ObjectMapper();
    private final MockEnvironment env = new MockEnvironment()
            .withProperty("spring.ai.openai.chat.api-key", "chat-secret")
            .withProperty("spring.ai.openai.embedding.api-key", "embedding-secret");
    private final ServiceClients clients = new ServiceClients(env, new WebSearchProperties(), json);
    private final AiSettingsStore store = mock(AiSettingsStore.class);

    private AiRuntime runtime() {
        when(store.load()).thenReturn(Map.of());
        when(store.writable()).thenReturn(true);
        return new AiRuntime(clients, store);
    }

    @Test
    void encryptedRowsAreBoundToTheirRevisionAndSection() throws Exception {
        var db = new AiSettingsStore(null, json, "af".repeat(32));
        var spec = clients.defaults.get(CHAT);
        byte[] row = db.encrypt(CHAT, 1, spec);
        assertThat(row).isNotEqualTo(db.encrypt(CHAT, 1, spec));
        assertThat(db.decrypt(CHAT, 1, row)).isEqualTo(spec);
        assertThatThrownBy(() -> db.decrypt(WEB, 1, row)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> db.decrypt(CHAT, 2, row)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AiSettingsStore(null,json,"01".repeat(32)).decrypt(CHAT,1,row))
                .isInstanceOf(IllegalStateException.class);
        assertThat(json.writeValueAsString(runtime().view())).doesNotContain("chat-secret", "embedding-secret");
    }

    @Test
    void noImplicitKeyTransferAndNoPrivateDestination() {
        var old = clients.defaults.get(CHAT);
        var next = new Spec("openai","http://127.0.0.1","model",0.2,true,"","",List.of());
        assertThatThrownBy(() -> clients.validate(CHAT, next, old)).hasMessageContaining("重新输入");
        var explicit = new Spec("openai",next.url(),"model",0.2,true,"","new-key",List.of());
        assertThatThrownBy(() -> clients.validate(CHAT, explicit, old)).hasMessageContaining("HTTPS");
        assertThat(clients.validate(CHAT, old.masked(), old).key()).isEqualTo("chat-secret");
        assertThatThrownBy(() -> clients.validate(CHAT, new Spec("openai",old.url(),"m",3d,true,"","",List.of()),old))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void newPricesOnlyAffectNewRequestsAndResetPreservesVersion() {
        var runtime = runtime();
        var old = runtime.current();
        var prices = new Request(0, prices(List.of(new Rate("*", BigDecimal.ONE, BigDecimal.TEN))));
        runtime.change(PRICING, prices, 7, Action.SAVE);
        assertThat(runtime.current().prices().calculate("custom",1000,500)).isEqualByComparingTo("6");
        assertThat(runtime.using(old, () -> runtime.current().prices().calculate("custom",1000,500)))
                .isEqualByComparingTo("0.0018");
        assertThat(old.pin(Flux.deferContextual(ctx -> Flux.just(ctx.get(AiRuntime.Snapshot.class))))
                .blockFirst()).isSameAs(old);
        assertThatThrownBy(() -> runtime.change(PRICING, prices, 7, Action.SAVE)).hasMessageContaining("刷新");
        var view = runtime.change(PRICING, new Request(1,null), 7, Action.RESET).sections().get(PRICING);
        assertThat(view.revision()).isEqualTo(2);
        assertThat(view.overridden()).isFalse();
        assertThat(runtime.current().prices().calculate("custom",1000,500)).isEqualByComparingTo("0.0018");
    }

    @Test
    void failedCommitOrMissingKeyDoesNotPublish() {
        var runtime = runtime();
        var before = runtime.current();
        var prices = new Request(0, clients.defaults.get(PRICING));
        doThrow(new IllegalStateException()).when(store).write(eq(PRICING), any(), eq(7L));
        assertThatThrownBy(() -> runtime.change(PRICING, prices, 7, Action.SAVE)).isInstanceOf(IllegalStateException.class);
        when(store.writable()).thenReturn(false);
        assertThatThrownBy(() -> runtime.change(PRICING, prices, 7, Action.SAVE)).hasMessageContaining("DOCTRACE_CONFIG_KEY");
        assertThat(runtime.current()).isSameAs(before);
        assertThatThrownBy(() -> prices(List.of(new Rate("no-default", BigDecimal.ZERO, BigDecimal.ONE))))
                .hasMessageContaining("默认");
    }
}
