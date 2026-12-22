package com.doctrace.rag.common;

import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.doctrace.rag.assistant.support.config.AssistantPromptContextBuilder;
import com.doctrace.rag.qa.config.QaChatClientConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.generation.augmentation.ContextualQueryAugmenter;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PromptOrderTest {
    private final AssistantPromptContextBuilder builder = new AssistantPromptContextBuilder();

    @Test
    void knowledgeRulesAreSharedAcrossSessionsAndGroups() {
        String first = builder.buildChatInstruction(101L, AssistantToolMode.KB_SEARCH, 7L, false);
        String second = builder.buildChatInstruction(202L, AssistantToolMode.KB_SEARCH, 8L, false);
        assertThat(first).containsSubsequence("当前模式：KB_SEARCH", "knowledgeBaseSearch",
                "## 知识库检索模式", "当前会话ID：101", "当前知识库组ID：7")
                .doesNotContain("## 联网工具");
        assertThat(second).isEqualTo(first.replace("当前会话ID：101", "当前会话ID：202")
                .replace("当前知识库组ID：7", "当前知识库组ID：8"));
    }

    @Test
    void chatRulesPrecedeSessionIdWithAndWithoutWeb() {
        String chat = builder.buildChatInstruction(101L, AssistantToolMode.CHAT, null, false);
        String web = builder.buildChatInstruction(101L, AssistantToolMode.CHAT, null, true);
        assertThat(chat).containsSubsequence("当前模式：CHAT", "askUser", "当前会话ID：101")
                .doesNotContain("当前知识库组ID", "## 联网工具");
        assertThat(web).containsSubsequence("当前模式：CHAT", "askUser", "## 联网工具",
                "webSearch", "webFetch", "当前会话ID：101").doesNotContain("当前知识库组ID");
    }

    @Test
    void qaRulesPrecedeQuestionAndRetrievedEvidence() {
        var config = new QaChatClientConfiguration();
        String query = config.qaUserPromptTemplate().render(Map.of(
                "question", "如何申请调休？", "evidenceLevel", "PARTIAL", "evidenceGuidance", "只回答已知部分"));
        var augmenter = ContextualQueryAugmenter.builder()
                .promptTemplate(config.qaRagContextPromptTemplate()).allowEmptyContext(true).build();
        String prompt = augmenter.augment(new Query(query), List.of(new Document("提交申请表"))).text();
        assertThat(prompt).containsSubsequence("执行要求", "每条证据都有 evidenceId", "只能基于这些证据回答",
                "如何申请调休？", "证据等级", "PARTIAL", "只回答已知部分", "以下是可用证据", "提交申请表");
    }
}
