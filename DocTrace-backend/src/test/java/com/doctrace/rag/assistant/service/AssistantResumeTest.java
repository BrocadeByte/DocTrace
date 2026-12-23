package com.doctrace.rag.assistant.service;

import com.doctrace.rag.assistant.model.vo.message.AssistantMessageVO;
import com.doctrace.rag.assistant.mapper.AssistantMessageMapper;
import com.doctrace.rag.assistant.model.dto.chat.AssistantChatRequest;
import com.doctrace.rag.assistant.model.dto.chat.AssistantResumeRequest;
import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.doctrace.rag.engine.web.WebSearchProvider;
import com.doctrace.rag.assistant.model.entity.AssistantMessageEntity;
import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;
import com.doctrace.rag.auth.CurrentUserService;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.common.exception.ForbiddenException;
import com.doctrace.rag.group.service.GroupMembershipService;
import com.doctrace.rag.metrics.collector.LlmUsageCollector;
import com.doctrace.rag.settings.AiRuntime;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AssistantResumeTest {
    private final UUID run = UUID.randomUUID();
    private final AssistantMessageMapper messages = mock(AssistantMessageMapper.class);
    private final AssistantConversationService conversation = mock(AssistantConversationService.class);
    private final GroupMembershipService groups = mock(GroupMembershipService.class);
    private final CurrentUserService user = mock(CurrentUserService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final AiRuntime runtime = mock(AiRuntime.class);
    private final AiRuntime.Snapshot models = mock(AiRuntime.Snapshot.class);
    private final AssistantService service = new AssistantService(messages, conversation,
            mock(com.doctrace.rag.assistant.mapper.AssistantSessionMapper.class), groups, user, json, mock(LlmUsageCollector.class), runtime);

    @BeforeEach
    void setup() throws Exception {
        when(runtime.current()).thenReturn(models);
        when(user.requireBusinessUser()).thenReturn(new CurrentUserService.CurrentUser(1L, "test", "测试"));
        when(messages.lockSession(7L, 1L)).thenReturn(7L);
        var row = new AssistantMessageEntity();
        row.setId(15L);
        row.setGroupId(22L);
        row.setToolMode("KB_SEARCH");
        var prompt = new AssistantClarification.Question("要查询什么？", null, List.of(), false);
        row.setStructuredPayload(json.writeValueAsString(new AssistantClarification(run, "ask1", "查询政策",
                prompt, AssistantClarification.Status.WAITING_CONFIRMATION, null)));
        when(messages.selectPending(7L)).thenReturn(row);
    }

    @Test
    void refusesOtherSessionAndStaleTask() {
        assertThatThrownBy(() -> service.resume(new AssistantResumeRequest(8L, run,
                AssistantResumeRequest.Action.ORIGINAL, null, null))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.resume(new AssistantResumeRequest(7L, UUID.randomUUID(),
                AssistantResumeRequest.Action.ORIGINAL, null, null))).isInstanceOf(BusinessException.class);
        verify(messages, never()).resolvePending(anyLong(), anyString());
        verifyNoInteractions(conversation);
    }

    @Test
    void revokedAccessCannotReadCheckpointOrConsumeQuestion() {
        when(groups.requireGroupReadable(22L)).thenThrow(new ForbiddenException("已退出"));
        assertThatThrownBy(() -> service.resume(new AssistantResumeRequest(7L, run,
                AssistantResumeRequest.Action.EDIT, null, "调休"))).isInstanceOf(ForbiddenException.class);
        verify(messages, never()).resolvePending(anyLong(), anyString());
        verifyNoInteractions(conversation);
    }

    @Test
    void duplicateSubmitDoesNotResumeTwice() {
        when(messages.resolvePending(eq(15L), anyString())).thenReturn(0);
        assertThatThrownBy(() -> service.resume(new AssistantResumeRequest(7L, run,
                AssistantResumeRequest.Action.CANCEL, null, null)))
                .isInstanceOf(BusinessException.class).hasMessageContaining("已处理");
        verifyNoInteractions(conversation);
    }

    @Test
    void cancelRemovesOnlyThisRunsCheckpointWithoutCallingModel() {
        when(messages.resolvePending(eq(15L), contains("CANCELLED"))).thenReturn(1);
        var result = service.resume(new AssistantResumeRequest(7L, run,
                AssistantResumeRequest.Action.CANCEL, null, null));
        assertThat(result.confirmation().status()).isEqualTo(AssistantClarification.Status.CANCELLED);
        verify(messages).deleteCheckpointThread("user:1:session:7:run:" + run);
        verifyNoInteractions(conversation, groups);
    }

    @Test
    void onlyConsumeConfirmationAfterSuccessfulGeneration() {
        allowGeneration();
        var request = new AssistantResumeRequest(7L, run, AssistantResumeRequest.Action.ORIGINAL, null, null);
        var first = service.resume(request);
        when(messages.writeRun(anyString(), anyString(), anyString(), any(), any())).thenReturn(1);
        service.finish(first, "FAILED", "", "失败", null);
        verify(messages, never()).resolvePending(anyLong(), anyString());
        verify(messages, never()).deleteCheckpointThread(anyString());

        var second = service.resume(request);
        when(messages.resolvePending(eq(15L), contains("ANSWERED"))).thenReturn(1);
        service.finish(second, "COMPLETED", "已完成", null, null);
        verify(messages).deleteCheckpointThread("user:1:session:7:run:" + run);
    }

    private void allowGeneration() {
        var question = mock(AssistantMessageVO.class);
        when(question.messageId()).thenReturn(21L);
        when(conversation.saveUserMessage(eq(1L), any())).thenReturn(question);
        when(messages.insert(any(AssistantMessageEntity.class))).thenAnswer(inv -> {
            inv.getArgument(0, AssistantMessageEntity.class).setId(22L);
            return 1;
        });
    }

    @Test
    void chatFollowsServerCapabilityRegardlessOfLegacyFlag() {
        allowGeneration();
        when(messages.selectPending(7L)).thenReturn(null);
        when(models.web()).thenReturn(mock(WebSearchProvider.class));
        var chat = new AssistantChatRequest(7L, "查资料", AssistantToolMode.CHAT, null);
        assertThat(service.prepare(chat).request().webSearchEnabled()).isTrue();

        var legacy = new AssistantChatRequest(7L, "查资料", AssistantToolMode.CHAT, null, null, true);
        when(models.web()).thenReturn(null);
        assertThat(service.prepare(legacy).request().webSearchEnabled()).isFalse();
        verifyNoInteractions(groups);
    }

    @Test
    void unreadableGroupStopsBeforeSavingOrStartingGeneration() {
        when(messages.selectPending(7L)).thenReturn(null);
        var denied = new BusinessException("无权读取该小组");
        when(groups.requireGroupReadable(22L)).thenThrow(denied);
        var kb = new AssistantChatRequest(7L, "查资料", AssistantToolMode.KB_SEARCH, 22L);
        assertThatThrownBy(() -> service.prepare(kb)).isSameAs(denied);
        verifyNoInteractions(conversation, runtime);
    }

    @Test
    void knowledgeModeKeepsWebOffWhenServiceIsAvailable() {
        allowGeneration();
        when(messages.selectPending(7L)).thenReturn(null);
        when(models.web()).thenReturn(mock(WebSearchProvider.class));
        var kb = new AssistantChatRequest(7L, "查资料", AssistantToolMode.KB_SEARCH, 22L);
        assertThat(service.prepare(kb).request().webSearchEnabled()).isFalse();
        verify(groups).requireGroupReadable(22L);
    }

    @Test
    void chatResumeUsesCurrentCapabilityInsteadOfCardFlag() throws Exception {
        allowGeneration();
        var row = messages.selectPending(7L);
        row.setToolMode("CHAT");
        row.setGroupId(null);
        var resume = new AssistantResumeRequest(7L, run, AssistantResumeRequest.Action.EDIT, null, "确认");
        when(models.web()).thenReturn(mock(WebSearchProvider.class));
        assertThat(service.resume(resume).request().webSearchEnabled()).isTrue();

        var card = json.readValue(row.getStructuredPayload(), AssistantClarification.class);
        row.setStructuredPayload(json.writeValueAsString(new AssistantClarification(run, card.callId(),
                card.originalQuestion(), card.prompt(), card.status(), null, true)));
        when(models.web()).thenReturn(null);
        assertThat(service.resume(resume).request().webSearchEnabled()).isFalse();
        verifyNoInteractions(groups);
    }

    @Test
    void rejectsWebFlagInKnowledgeModeBeforeSavingMessage() {
        var request = new AssistantChatRequest(7L, "查资料",
                AssistantToolMode.KB_SEARCH, 22L, null, true);
        assertThatThrownBy(() -> service.prepare(request)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("知识库模式不支持联网搜索");
        verifyNoInteractions(conversation);
    }

    @Test
    void concurrentResumeIsBlockedUnderSessionLock() {
        when(messages.generating(7L)).thenReturn(true);
        assertThatThrownBy(() -> service.resume(new AssistantResumeRequest(7L, run,
                AssistantResumeRequest.Action.ORIGINAL, null, null))).hasMessageContaining("正在生成");
        verifyNoInteractions(conversation);
    }
}
