package com.doctrace.rag.assistant.model.vo.chat;

import com.doctrace.rag.common.exception.BusinessException;

import com.doctrace.rag.schedule.ScheduleService.Change;
import java.util.List;
import java.util.UUID;

/** 只保存可展示的提问与恢复标识，图状态由 PostgresSaver 保存。 */
public record AssistantClarification(
        UUID runId, String callId, String originalQuestion, Question prompt, Status status, String answer,
        boolean webSearchEnabled, Change schedule
) {
    public AssistantClarification(UUID runId, String callId, String originalQuestion, Question prompt,
                                  Status status, String answer, boolean webSearchEnabled) {
        this(runId, callId, originalQuestion, prompt, status, answer, webSearchEnabled, null);
    }

    public AssistantClarification(UUID runId, String callId, String originalQuestion, Question prompt,
                                  Status status, String answer) {
        this(runId, callId, originalQuestion, prompt, status, answer, false);
    }

    public enum Status { WAITING_CONFIRMATION, ANSWERED, CANCELLED }

    public record Question(String question, String description, List<String> options, boolean allowMultiple) {
        public Question {
            if (argumentError(question, description, options) != null) {
                throw new BusinessException("澄清问题格式异常，请重新提问");
            }
            options = options == null ? List.of() : options.stream().map(String::strip).distinct().toList();
        }

        public static String argumentError(String question, String description, List<String> options) {
            if (question == null || question.isBlank() || question.length() > 500) {
                return "question 必须是非空字符串且不超过 500 字。";
            }
            if (description != null && description.length() > 500) {
                return "description 不能超过 500 字。";
            }
            if (options != null && (options.size() > 6 || options.stream()
                    .anyMatch(option -> option == null || option.isBlank() || option.length() > 500))) {
                return "options 最多包含 6 个选项，每项须为不超过 500 字的非空字符串。";
            }
            return null;
        }
    }

    public AssistantClarification resolve(String response) {
        return new AssistantClarification(runId, callId, originalQuestion, prompt,
                response == null ? Status.CANCELLED : Status.ANSWERED, response, webSearchEnabled, schedule);
    }
}
