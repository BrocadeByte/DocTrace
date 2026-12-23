package com.doctrace.rag.assistant.agent;

import com.alibaba.cloud.ai.graph.checkpoint.Checkpoint;
import com.doctrace.rag.assistant.mapper.AssistantMessageMapper;
import com.doctrace.rag.assistant.memory.AssistantShortTermMemoryHook;
import com.doctrace.rag.assistant.model.dto.chat.AssistantChatRequest;
import com.doctrace.rag.assistant.model.dto.chat.AssistantResumeRequest.Action;
import com.doctrace.rag.assistant.model.dto.chat.AssistantResumeRequest;
import com.doctrace.rag.assistant.model.enums.AssistantToolMode;
import com.doctrace.rag.assistant.model.vo.chat.AssistantClarification;
import com.doctrace.rag.assistant.service.AssistantConversationService;
import com.doctrace.rag.assistant.support.config.AssistantPromptContextBuilder;
import com.doctrace.rag.assistant.support.config.AssistantRunnableConfigFactory;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.engine.web.WebSearchProperties;
import com.doctrace.rag.engine.web.WebSearchProvider;
import com.doctrace.rag.engine.web.WebSearchService;
import com.doctrace.rag.settings.AiRuntime;
import com.doctrace.rag.qa.rag.RetrievedEvidenceBundle;
import com.doctrace.rag.qa.rag.RetrievalStatus;
import com.doctrace.rag.qa.service.QaRetrievalService;
import com.doctrace.rag.qa.support.CitationAssembler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AssistantInterruptTest {
    private final ChatModel model = mock(ChatModel.class);
    private final QaRetrievalService retrieval = mock(QaRetrievalService.class);
    private final AssistantConversationService history = mock(AssistantConversationService.class);
    private final AssistantChatRequest input = new AssistantChatRequest(101L, "公司调修政策", AssistantToolMode.KB_SEARCH, 7L);
    private final List<Prompt> prompts = new ArrayList<>();

    private AssistantAgentFacade agent(AssistantCheckpointStore store) {
        return agent(store, mock(WebSearchService.class));
    }

    private AssistantAgentFacade agent(AssistantCheckpointStore store, WebSearchService web) {
        when(history.loadConversationContext(1L, 101L, 10))
                .thenReturn(new AssistantConversationService.AssistantConversationContext(null, null, null, List.of()));
        return new AssistantAgentFacade(new AssistantReactAgentFactory(model,
                new AssistantShortTermMemoryHook(history), new AssistantKnowledgeBaseTool(retrieval)),
                new AssistantRunnableConfigFactory(), new AssistantPromptContextBuilder(), store, new ObjectMapper(), web);
    }

    private AssistantMessage.ToolCall ask() {
        return new AssistantMessage.ToolCall("ask_1", "function", "askUser",
                """
                {"question":"你想查哪项政策？","options":["调休","调薪"],"allowMultiple":false}
                """);
    }

    private AssistantMessage.ToolCall search() {
        return new AssistantMessage.ToolCall("search_1", "function", "knowledgeBaseSearch",
                """
                {"query":"公司调薪政策"}
                """);
    }

    private ChatResponse response(AssistantMessage.ToolCall... tools) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder()
                .content(tools.length == 0 ? "已查询调薪政策" : "").toolCalls(List.of(tools)).build())));
    }

    private void script(ChatResponse... replies) {
        var step = new AtomicInteger();
        when(model.stream(any(Prompt.class))).thenAnswer(inv -> {
            prompts.add(inv.getArgument(0));
            return Flux.just(replies[step.getAndIncrement()]);
        });
        when(model.call(any(Prompt.class))).thenAnswer(inv -> {
            prompts.add(inv.getArgument(0));
            return replies[step.getAndIncrement()];
        });
        var docs = List.of(new Document("文件名：薪酬.pdf\n公司调薪政策",
                Map.of("documentId", 12L, "chunkId", 86L, "chunkIndex", 3, "fileName", "薪酬.pdf")));
        when(retrieval.retrieveEvidence(7L, "公司调薪政策")).thenReturn(
                new QaRetrievalService.QaRetrievalResult(new RetrievedEvidenceBundle(
                        docs, null, "按证据回答"), new CitationAssembler().assembleDocuments(docs)));
    }

    @Test
    void citationSnapshotMatchesFirstHitPerFileAndTruncatesAtCodePointBoundary() {
        script(response(search()), response());
        var docs = List.of(
                new Document("甲".repeat(398) + "🌊后续",
                        Map.of("documentId", 1L, "chunkId", 11L, "fileName", "A.pdf")),
                new Document("同一文件的另一切片",
                        Map.of("documentId", 1L, "chunkId", 12L, "fileName", "A.pdf")),
                new Document("文件名：B.pdf\n第二份材料",
                        Map.of("documentId", 2L, "chunkId", 21L, "fileName", "B.pdf")));
        var citations = new CitationAssembler().assembleDocuments(docs);
        when(retrieval.retrieveEvidence(7L, "公司调薪政策")).thenReturn(
                new QaRetrievalService.QaRetrievalResult(new RetrievedEvidenceBundle(docs, null, "按证据回答"), citations));
        var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, delta -> {});
        assertThat(result.citations()).extracting(c -> c.snippet())
                .containsExactly("甲".repeat(398) + "🌊…", "第二份材料");
        assertThat(citations).allMatch(c -> c.snippet() == null);
    }

    @Test
    void modelCannotOverrideGroupInToolArguments() {
        var call = new AssistantMessage.ToolCall("search_1", "function", "knowledgeBaseSearch",
                """
                {"query":"公司调薪政策","groupId":999}
                """);
        script(response(call), response());
        agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, null);
        verify(retrieval).retrieveEvidence(7L, "公司调薪政策");
        verifyNoMoreInteractions(retrieval);
        var options = (ToolCallingChatOptions) prompts.getFirst().getOptions();
        assertThat(options.getToolCallbacks()).extracting(tool -> tool.getToolDefinition())
                .filteredOn(def -> def.name().equals(AssistantKnowledgeBaseTool.TOOL_NAME))
                .singleElement().satisfies(def -> assertThat(def.inputSchema())
                        .contains("query").doesNotContain("groupId", "toolContext"));
    }

    @Test
    void noKnowledgeSearchMeansNoCitations() {
        script(response());
        var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, delta -> {});
        assertThat(result.citations()).isEmpty();
        verifyNoInteractions(retrieval);
    }

    @Test
    void emptyOrFailedRetrievalStopsBeforeAnotherModelRequest() {
        for (var status : List.of(RetrievalStatus.EMPTY_KNOWLEDGE_BASE, RetrievalStatus.NO_MATCH,
                RetrievalStatus.RETRIEVAL_FAILED, RetrievalStatus.PARTIAL_NO_MATCH)) {
            prompts.clear();
            script(response(search()));
            when(retrieval.retrieveEvidence(7L, "公司调薪政策")).thenReturn(
                    new QaRetrievalService.QaRetrievalResult(RetrievedEvidenceBundle.empty(status), List.of()));
            var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, text -> {});
            assertThat(result.reply()).isEqualTo(status.message());
            assertThat(prompts).hasSize(1);
        }
    }

    @Test
    void toolExceptionIsNotSentToModelOrUser() {
        script(response(search()));
        when(retrieval.retrieveEvidence(7L, "公司调薪政策")).thenThrow(new BusinessException("internal details"));
        var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, null);
        assertThat(result.reply()).isEqualTo(RetrievalStatus.RETRIEVAL_FAILED.message());
        assertThat(prompts).hasSize(1);
    }

    @Test
    void partialAnswerKeepsWarningAndOnlyCallsSearchOnce() {
        script(response(search()), response());
        when(retrieval.retrieveEvidence(7L, "公司调薪政策")).thenReturn(
                new QaRetrievalService.QaRetrievalResult(new RetrievedEvidenceBundle(
                        List.of(new org.springframework.ai.document.Document("调薪政策")), null, "按证据回答",
                        RetrievalStatus.PARTIAL_SUCCESS), List.of()));
        var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, delta -> {});
        assertThat(result.reply()).isEqualTo(RetrievalStatus.PARTIAL_SUCCESS.notice() + "已查询调薪政策");
        verify(retrieval).retrieveEvidence(7L, "公司调薪政策");
    }

    @Test
    void repeatedSearchCannotInvokeRetrievalTwice() {
        script(response(search(), new AssistantMessage.ToolCall("search_2", "function", "knowledgeBaseSearch", search().arguments())), response());
        var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, null);
        assertThat(result.reply()).isEqualTo("已查询调薪政策");
        verify(retrieval).retrieveEvidence(7L, "公司调薪政策");
        assertThat(prompts).hasSize(2);
    }

    @Test
    void clearQuestionBypassesReview() {
        script(response(search()), response());
        var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, null);
        assertThat(result.reply()).isEqualTo("已查询调薪政策");
        verify(retrieval).retrieveEvidence(7L, "公司调薪政策");
    }

    @Test
    void invalidBatchReturnsPairedErrorsAndAllowsOneCorrectionBeforeRetrieval() {
        var missing = new AssistantMessage.ToolCall("missing", "function", "knowledgeBaseSearch", "{}");
        var malformed = new AssistantMessage.ToolCall("malformed", "function", "knowledgeBaseSearch", "{");
        script(response(missing, malformed), response(search()), response());

        var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, text -> {});

        assertThat(result.reply()).isEqualTo("已查询调薪政策");
        assertThat(prompts).hasSize(3);
        assertThat(prompts.get(1).getInstructions()).anySatisfy(message -> {
            assertThat(message).isInstanceOf(AssistantMessage.class);
            assertThat(((AssistantMessage) message).getToolCalls()).containsExactly(missing,
                    new AssistantMessage.ToolCall("malformed", "function", "knowledgeBaseSearch", "{}"));
        }).anySatisfy(message -> {
            assertThat(message).isInstanceOf(ToolResponseMessage.class);
            assertThat(((ToolResponseMessage) message).getResponses())
                    .satisfiesExactly(
                            error -> assertArgumentError(error, "missing", "knowledgeBaseSearch", "query"),
                            error -> assertArgumentError(error, "malformed", "knowledgeBaseSearch", "JSON"));
        });
        verify(retrieval).retrieveEvidence(7L, "公司调薪政策");
        verifyNoMoreInteractions(retrieval);
    }

    @Test
    void secondInvalidBatchStopsAcrossToolNames() {
        var blank = new AssistantMessage.ToolCall("blank", "function", "knowledgeBaseSearch", "{\"query\":\" \"}");
        var invalidAsk = new AssistantMessage.ToolCall("invalid_ask", "function", AskUserTool.NAME, "{}");
        script(response(blank), response(invalidAsk, search()));
        var store = mock(AssistantCheckpointStore.class);

        var result = agent(store).execute(1L, input, null, text -> {});

        assertThat(result.reply()).contains("工具参数有误");
        assertThat(result.clarification()).isNull();
        assertThat(prompts).hasSize(2);
        verifyNoInteractions(retrieval, store);
    }

    @Test
    void invalidClarificationCanBeCorrectedAndUsesTheSameBudgetAfterResume() {
        var badAsk = new AssistantMessage.ToolCall("bad_ask", "function", AskUserTool.NAME,
                "{\"question\":\" \"}");
        var badSearch = new AssistantMessage.ToolCall("bad_search", "function", "knowledgeBaseSearch",
                "{\"query\":[]}");
        script(response(badAsk), response(ask()), response(badSearch));
        var store = mock(AssistantCheckpointStore.class);
        var facade = agent(store);

        var card = facade.execute(1L, input, null, text -> {}).clarification();
        assertThat(card.prompt().options()).containsExactly("调休", "调薪");
        assertThat(prompts.get(1).getInstructions()).anySatisfy(message -> {
            assertThat(message).isInstanceOf(ToolResponseMessage.class);
            assertThat(((ToolResponseMessage) message).getResponses()).singleElement().satisfies(error ->
                    assertArgumentError(error, "bad_ask", AskUserTool.NAME, "question"));
        });
        var saved = ArgumentCaptor.forClass(Checkpoint.class);
        verify(store).save(any(), saved.capture());
        when(store.load(any())).thenReturn(saved.getValue());
        var resume = new AssistantChatRequest(101L, "调薪", AssistantToolMode.KB_SEARCH, 7L);

        var result = facade.execute(1L, resume, card.resolve("调薪"), text -> {});

        assertThat(result.reply()).contains("工具参数有误");
        assertThat(prompts).hasSize(3);
        verifyNoInteractions(retrieval);
    }

    private void assertArgumentError(ToolResponseMessage.ToolResponse response, String id, String tool, String field) {
        assertThat(response.id()).isEqualTo(id);
        assertThat(response.name()).isEqualTo(tool);
        assertThat(response.responseData()).contains("INVALID_ARGS", field);
    }

    @Test
    void pausesBeforeRetrieval() {
        script(response(ask()));
        var result = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, null);
        assertThat(result.clarification().prompt().options()).containsExactly("调休", "调薪");
        verifyNoInteractions(retrieval);
    }

    @Test
    void mixedToolCallsCannotSearchBeforeConfirmation() {
        script(response(ask(), search()));
        assertThatThrownBy(() -> agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("包含其他工具");
        verifyNoInteractions(retrieval);
    }

    @Test
    void answersAreResolvedAgainstServerOptions() {
        script(response(ask()));
        var card = agent(mock(AssistantCheckpointStore.class)).execute(1L, input, null, null).clarification();
        assertThat(new AssistantResumeRequest(101L, card.runId(), Action.SELECT, List.of(1), null)
                .answerFor(card)).isEqualTo("调薪");
        assertThatThrownBy(() -> new AssistantResumeRequest(101L, card.runId(), Action.SELECT, List.of(1, 0), null)
                .answerFor(card)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> new AssistantResumeRequest(101L, card.runId(), Action.SELECT, List.of(8), null)
                .answerFor(card)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> new AssistantResumeRequest(101L, card.runId(), Action.EDIT, null, "  ")
                .answerFor(card)).isInstanceOf(BusinessException.class);
        assertThat(new AssistantResumeRequest(101L, card.runId(), Action.EDIT, null, " 晋升条件 ")
                .answerFor(card)).isEqualTo("晋升条件");
        assertThat(new AssistantResumeRequest(101L, card.runId(), Action.ORIGINAL, null, null)
                .answerFor(card)).isEqualTo(input.message());
        assertThat(new AssistantResumeRequest(101L, card.runId(), Action.CANCEL, null, null)
                .answerFor(card)).isNull();
    }

    @Test
    void chatRemainsIndependentOfCheckpoints() {
        script(response());
        var store = mock(AssistantCheckpointStore.class);
        var text = new AssistantChatRequest(101L, "你好", AssistantToolMode.CHAT, null);
        assertThat(agent(store).execute(1L, text, null, null).clarification()).isNull();
        verifyNoInteractions(store, retrieval);
        var options = (ToolCallingChatOptions) prompts.getFirst().getOptions();
        assertThat(options.getToolCallbacks()).extracting(tool -> tool.getToolDefinition().name())
                .containsExactly(AskUserTool.NAME);
    }

    @Test
    void chatWithWebCanAnswerDirectlyOrClarifyBeforeSearching() {
        var runtime = mock(AiRuntime.class);
        var models = mock(AiRuntime.Snapshot.class);
        var provider = mock(WebSearchProvider.class);
        when(runtime.current()).thenReturn(models);
        when(models.web()).thenReturn(provider);
        var store = mock(AssistantCheckpointStore.class);
        var facade = agent(store, new WebSearchService(new WebSearchProperties(), runtime));
        var hello = new AssistantChatRequest(101L, "你好", AssistantToolMode.CHAT, null, null, true);
        var query = new AssistantChatRequest(101L, "查公开的调修政策", AssistantToolMode.CHAT, null, null, true);
        var searchWeb = new AssistantMessage.ToolCall("web_1", "function", "webSearch",
                """
                {"queries":["调薪政策"]}
                """);
        var answer = new ChatResponse(List.of(new Generation(new AssistantMessage("公开资料 [W1]"))));
        script(response(), response(ask()), response(searchWeb), answer);
        assertThat(facade.execute(1L, hello, null, null).webCitations()).isEmpty();
        var card = facade.execute(1L, query, null, null).clarification();
        assertThat(card.webSearchEnabled()).isTrue();
        verifyNoInteractions(provider, retrieval);

        var saved = ArgumentCaptor.forClass(Checkpoint.class);
        verify(store).save(any(), saved.capture());
        when(store.load(any())).thenReturn(saved.getValue());
        when(provider.search(eq("调薪政策"), anyInt())).thenReturn(List.of(
                new WebSearchProvider.Page("政策", "https://example.org/news", "公告", "")));
        var progress = new ArrayList<String>();
        var result = facade.execute(1L, query, card.resolve("调薪"), ignored -> {}, reactor.core.publisher.Mono.never(), progress::add);
        verify(provider).search(eq("调薪政策"), anyInt());
        verifyNoInteractions(retrieval);
        assertThat(progress).anyMatch(step -> step.contains("正在搜索"));
        assertThat(result.webCitations()).singleElement().satisfies(source ->
                assertThat(source.url()).isEqualTo("https://example.org/news"));
    }

    @Test
    void webArgumentFailuresCloseToolsButKeepAvailableEvidence() {
        var runtime = mock(AiRuntime.class);
        var models = mock(AiRuntime.Snapshot.class);
        var provider = mock(WebSearchProvider.class);
        when(runtime.current()).thenReturn(models);
        when(models.web()).thenReturn(provider);
        when(provider.search(eq("调薪政策"), anyInt())).thenReturn(List.of(
                new WebSearchProvider.Page("政策", "https://example.org/news", "公告", "")));
        var web = new WebSearchService(new WebSearchProperties(), runtime);
        var request = new AssistantChatRequest(101L, "查公开的调薪政策", AssistantToolMode.CHAT, null, null, true);
        var search = new AssistantMessage.ToolCall("search", "function", "webSearch", "{\"queries\":[\"调薪政策\"]}");
        var badFetch = new AssistantMessage.ToolCall("bad_fetch", "function", "webFetch", "{\"url\":\"https:\"}");
        var badSearch = new AssistantMessage.ToolCall("bad_search", "function", "webSearch", "{\"queries\":\"调薪政策\"}");
        var answer = new ChatResponse(List.of(new Generation(new AssistantMessage("公开资料 [W1]"))));
        script(response(search), response(badFetch), response(badSearch), answer);

        var result = agent(mock(AssistantCheckpointStore.class), web).execute(1L, request, null, text -> {});

        assertThat(result.reply()).isEqualTo("公开资料 [W1]");
        assertThat(result.webCitations()).hasSize(1);
        assertThat(prompts).hasSize(4);
        assertThat(prompts.get(3).getOptions()).isInstanceOfSatisfying(ToolCallingChatOptions.class,
                options -> assertThat(options.getToolCallbacks()).isEmpty());
        assertThat(prompts.get(3).getInstructions()).anySatisfy(message -> {
            assertThat(message).isInstanceOf(ToolResponseMessage.class);
            assertThat(((ToolResponseMessage) message).getResponses()).singleElement().satisfies(error ->
                    assertArgumentError(error, "bad_search", "webSearch", "queries"));
        });
        verify(provider).search(eq("调薪政策"), anyInt());
        verify(provider, never()).fetch(any());
    }

    @Test
    void feedbackReachesNextModelStepAndFollowUpSearch() {
        var store = mock(AssistantCheckpointStore.class);
        script(response(ask()), response(search()), response());
        var paused = agent(store).execute(1L, input, null, null).clarification();
        var saved = ArgumentCaptor.forClass(Checkpoint.class);
        verify(store).save(any(), saved.capture());
        when(store.load(any())).thenReturn(saved.getValue());
        resumeAndVerify(store, paused.resolve("调薪"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ARGUS_TEST_PG_URL", matches = ".+")
    void restoresArgumentCorrectionBudgetOnAnotherInstanceFromPostgres() throws Exception {
        var db = new DataSourceProperties();
        db.setUrl(System.getenv("ARGUS_TEST_PG_URL"));
        db.setUsername(System.getenv("ARGUS_TEST_PG_USER"));
        db.setPassword(System.getenv("ARGUS_TEST_PG_PASSWORD"));
        var dataSource = new DriverManagerDataSource(db.getUrl(), db.getUsername(), db.getPassword());
        new ResourceDatabasePopulator(new FileSystemResource("../sql/assistant-checkpoint.sql")).execute(dataSource);
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setMapperLocations(new ClassPathResource("mappers/assistant/AssistantMessageMapper.xml"));
        try (var session = factory.getObject().openSession(true)) {
            var badAsk = new AssistantMessage.ToolCall("bad_ask", "function", AskUserTool.NAME, "{");
            var badSearch = new AssistantMessage.ToolCall("bad_search", "function", "knowledgeBaseSearch", "{}");
            script(response(badAsk), response(ask()), response(badSearch));
            var card = agent(new AssistantCheckpointStore(db)).execute(1L, input, null, delta -> {}).clarification();
            String thread = AssistantCheckpointStore.thread(1L, input.sessionId(), card.runId());
            try {
                assertThat(card.prompt().question()).isEqualTo("你想查哪项政策？");
                var resume = new AssistantChatRequest(101L, "调薪", AssistantToolMode.KB_SEARCH, 7L);
                var result = agent(new AssistantCheckpointStore(db)).execute(1L, resume, card.resolve("调薪"), delta -> {});
                assertThat(result.reply()).contains("工具参数有误");
                assertThat(prompts).hasSize(3);
                verifyNoInteractions(retrieval);
            } finally {
                assertThat(session.getMapper(AssistantMessageMapper.class).deleteCheckpointThread(thread)).isEqualTo(1);
            }
        }
    }

    private void resumeAndVerify(AssistantCheckpointStore store, AssistantClarification answer) {
        verifyNoInteractions(retrieval);
        var deltas = new ArrayList<String>();
        var resume = new AssistantChatRequest(101L, "调薪", AssistantToolMode.KB_SEARCH, 7L);
        var result = agent(store).execute(1L, resume, answer, deltas::add);
        assertThat(result.citations()).singleElement().satisfies(c -> {
            assertThat(c.chunkId()).isEqualTo(86L);
            assertThat(c.snippet()).isEqualTo("公司调薪政策");
        });
        assertThat(result.reply()).isEqualTo("已查询调薪政策");
        assertThat(prompts).hasSize(3);
        assertThat(prompts.get(1).getInstructions()).anySatisfy(message ->
                assertThat(message.getText()).contains("[工具观察]", "调薪"));
        assertThat(prompts.get(1).getInstructions().getLast().getText()).isEqualTo("调薪");
        assertThat(prompts.get(2).getInstructions().getLast().getText()).isEqualTo("调薪");
        verify(retrieval).retrieveEvidence(7L, "公司调薪政策");
    }
}
