package com.doctrace.rag.assistant.model.dto.chat;

import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;
import com.doctrace.rag.common.exception.BusinessException;
import jakarta.validation.constraints.*;

import java.util.List;
import java.util.UUID;

public record AssistantResumeRequest(
        @NotNull @Positive Long sessionId,
        @NotNull UUID runId,
        @NotNull Action action,
        @Size(max = 6) List<@NotNull @PositiveOrZero Integer> optionIndexes,
        @Size(max = 4000) String customAnswer
) {
    public enum Action { SELECT, EDIT, ORIGINAL, CANCEL }

    public String answerFor(AssistantClarification pending) {
        return switch (action) {
            case CANCEL -> null;
            case ORIGINAL -> pending.originalQuestion();
            case EDIT -> {
                if (customAnswer == null || customAnswer.isBlank()) {
                    throw new BusinessException("请输入补充内容");
                }
                yield customAnswer.strip();
            }
            case SELECT -> {
                var prompt = pending.prompt();
                if (optionIndexes == null || optionIndexes.isEmpty()
                        || (!prompt.allowMultiple() && optionIndexes.size() != 1)
                        || optionIndexes.stream().distinct().count() != optionIndexes.size()
                        || optionIndexes.stream().anyMatch(i -> i == null || i < 0 || i >= prompt.options().size())) {
                    throw new BusinessException("请选择有效的选项");
                }
                yield String.join("、", optionIndexes.stream().map(prompt.options()::get).toList());
            }
        };
    }
}
