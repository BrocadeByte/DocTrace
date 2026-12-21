package com.doctrace.rag.assistant.generation;

import com.doctrace.rag.assistant.agent.AssistantAgentFacade;
import com.doctrace.rag.assistant.mapper.AssistantMessageMapper;
import com.doctrace.rag.assistant.memory.AssistantShortTermMemoryMaintenanceService;
import com.doctrace.rag.assistant.model.dto.chat.AssistantChatRequest;
import com.doctrace.rag.assistant.model.entity.AssistantMessageEntity;
import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.doctrace.rag.assistant.service.AssistantService;
import com.doctrace.rag.common.exception.BusinessException;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssistantGenerationTest {
    @Test
    void mapperXmlLoads() throws Exception {
        var config = new Configuration();
        for (String name : new String[]{"AssistantMessageMapper", "AssistantSessionMapper"}) {
            String path = "mappers/assistant/" + name + ".xml";
            try (var xml = getClass().getClassLoader().getResourceAsStream(path)) {
                new XMLMapperBuilder(xml, config, path, config.getSqlFragments()).parse();
            }
        }
    }

    @Test
    void snapshotAndDeltasDoNotOverlap() throws Exception {
        var task = new GenerationTask(null);
        var closed = new AtomicBoolean();
        task.append("段落🌊");
        var snapshot = task.read(-1, 0, closed);
        task.append("后续");
        var delta = task.read(snapshot.sequence(), 0, closed);
        assertThat(snapshot.text() + delta.text()).isEqualTo(task.freeze());
        task.append("迟到数据");
        assertThat(task.read(-1, 0, closed).text()).isEqualTo("段落🌊后续");
    }

    @Test
    void stopTwiceSavesOnceAndCancelsModel() throws Exception {
        var service = mock(AssistantService.class);
        var messages = mock(AssistantMessageMapper.class);
        var agent = mock(AssistantAgentFacade.class);
        var manager = new AssistantGenerationManager(service, messages, agent,
                mock(AssistantShortTermMemoryMaintenanceService.class));
        ReflectionTestUtils.setField(manager, "limit", 1);
        var id = UUID.randomUUID();
        var request = new AssistantChatRequest(7L, "测试", AssistantToolMode.CHAT, null);
        var context = new GenerationContext(1L, request, id.toString(), 11L, 12L, null, null);
        var row = new AssistantMessageEntity();
        row.setSessionId(7L);
        row.setStatus("STOPPED");
        when(messages.findRun(id.toString())).thenReturn(row);
        when(service.userId()).thenReturn(1L);
        var ready = new CountDownLatch(1);
        var cancelled = new CountDownLatch(1);
        when(agent.execute(eq(1L), eq(request), isNull(), any(), any(), any())).thenAnswer(inv -> {
            Consumer<String> output = inv.getArgument(3);
            Mono<Boolean> signal = inv.getArgument(4);
            output.accept("已输出");
            ready.countDown();
            if (Boolean.TRUE.equals(signal.block(Duration.ofSeconds(5)))) cancelled.countDown();
            throw new BusinessException("取消");
        });
        try {
            manager.start(() -> context);
            assertThat(ready.await(3, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> manager.start(() -> context)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> manager.stop(8L, id)).isInstanceOf(BusinessException.class);
            assertThat(manager.stop(7L, id)).isEqualTo("STOPPED");
            assertThat(manager.stop(7L, id)).isEqualTo("STOPPED");
            assertThat(cancelled.await(3, TimeUnit.SECONDS)).isTrue();
            verify(service).finish(context, "STOPPED", "已输出", null, null);
            verify(service, times(2)).authorize(1L, 7L, null);
        } finally {
            manager.shutdown();
        }
    }
}
