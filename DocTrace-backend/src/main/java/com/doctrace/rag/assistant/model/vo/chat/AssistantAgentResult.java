package com.doctrace.rag.assistant.model.vo.chat;

import com.doctrace.rag.qa.model.vo.AskQuestionResponse;
import com.doctrace.rag.engine.web.WebCitation;

import java.util.List;

public record AssistantAgentResult(
        /**
         * 助手回复的文本内容
         */
        String reply,
        /**
         * 知识库引用来源列表
         * <p>当工具模式为 KB_SEARCH 时包含检索到的文档引用信息</p>
         */
        List<AskQuestionResponse.Citation> citations,
        AssistantClarification clarification,
        List<WebCitation> webCitations
) {

    public AssistantAgentResult(String reply, List<AskQuestionResponse.Citation> citations) {
        this(reply, citations, null, List.of());
    }

    public AssistantAgentResult {
        citations = citations == null ? List.of() : List.copyOf(citations);
    }

    public static AssistantAgentResult withoutCitations(String reply) {
        return new AssistantAgentResult(reply, List.of());
    }
}
