package com.doctrace.rag.assistant.agent;

import com.doctrace.rag.qa.model.vo.AskQuestionResponse;
import com.doctrace.rag.qa.rag.RetrievalStatus;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** 每轮单独创建，跨工具和模型线程仅共享执行状态、提示与引用。 */
public class AssistantKnowledgeBaseToolResultHolder {
    enum State { NOT_STARTED, RUNNING, COMPLETED, FAILED }

    private final AtomicReference<State> state = new AtomicReference<>(State.NOT_STARTED);
    private volatile List<AskQuestionResponse.Citation> citations = List.of();
    private volatile RetrievalStatus status;
    private volatile RuntimeException failure;

    // 同一轮模型可能并发发出多个工具调用，只有第一次能取得执行权。
    boolean tryStart() {
        // 同一次模型输出可能包含多条调用，重复请求不能覆盖首条成功证据。
        return state.compareAndSet(State.NOT_STARTED, State.RUNNING);
    }

    void complete(RetrievalStatus status, List<AskQuestionResponse.Citation> citations) {
        this.citations = List.copyOf(citations);
        this.status = status;
        state.set(status == RetrievalStatus.RETRIEVAL_FAILED ? State.FAILED : State.COMPLETED);
    }

    void fail(RuntimeException failure) {
        this.failure = failure;
        complete(RetrievalStatus.RETRIEVAL_FAILED, List.of());
    }

    boolean started() {
        return state.get() != State.NOT_STARTED;
    }

    boolean hasEvidence() {
        return status == RetrievalStatus.SUCCESS || status == RetrievalStatus.PARTIAL_SUCCESS;
    }

    List<AskQuestionResponse.Citation> currentCitations() {
        return citations;
    }

    String terminalMessage() {
        if (status != null && status != RetrievalStatus.SUCCESS && status != RetrievalStatus.PARTIAL_SUCCESS) {
            return status.message();
        }
        return null;
    }

    RuntimeException failure() {
        return failure;
    }

    String notice() {
        return status == null ? "" : status.notice();
    }
}
