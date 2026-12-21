package com.doctrace.rag.assistant.model.vo.chat;

import com.doctrace.rag.common.exception.BusinessException;

import java.util.List;
import java.util.UUID;

/** 只保存可展示的提问与恢复标识，图状态由 PostgresSaver 保存。 */
public record AssistantClarification(
        UUID runId, String callId, String originalQuestion, Question prompt, Status status, String answer,
        boolean webSearchEnabled
) {
    public AssistantClarification(UUID runId, String callId, String originalQuestion, Question prompt,
                                  Status status, String answer) {
        this(runId, callId, originalQuestion, prompt, status, answer, false);
    }

    public enum Status { WAITING_CONFIRMATION, ANSWERED, CANCELLED }

    public record Question(String question, String description, List<String> options, boolean allowMultiple) {
        public Question {
            if (question == null || question.isBlank() || question.length() > 500
                    || (description != null && description.length() > 500)
                    || (options != null && (options.size() > 6 || options.stream()
                    .anyMatch(o -> o == null || o.isBlank() || o.length() > 500)))) {
                throw new BusinessException("澄清问题格式异常，请重新提问");
            }
            options = options == null ? List.of() : options.stream().map(String::strip).distinct().toList();
        }
    }

    public AssistantClarification resolve(String response) {
        return new AssistantClarification(runId, callId, originalQuestion, prompt,
                response == null ? Status.CANCELLED : Status.ANSWERED, response, webSearchEnabled);
    }
}
