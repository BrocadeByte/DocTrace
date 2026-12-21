package com.doctrace.rag.assistant.generation;

import com.doctrace.rag.assistant.model.dto.chat.AssistantChatRequest;
import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;

// runId 仅对应本次生成，确认卡中的 runId 仍归 Agent 图快照使用。
public record GenerationContext(Long user, AssistantChatRequest request, String runId, Long questionId,
                                Long messageId, AssistantClarification confirmation, Long cardId) {}
