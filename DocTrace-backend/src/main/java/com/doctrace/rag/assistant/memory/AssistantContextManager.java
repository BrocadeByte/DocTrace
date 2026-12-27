package com.doctrace.rag.assistant.memory;

import com.doctrace.rag.assistant.mapper.AssistantMessageMapper;
import com.doctrace.rag.assistant.mapper.AssistantSessionContextMapper;
import com.doctrace.rag.assistant.mapper.AssistantSessionMapper;
import com.doctrace.rag.assistant.model.entity.AssistantMessageEntity;
import com.doctrace.rag.assistant.model.entity.AssistantSessionContextEntity;
import com.doctrace.rag.common.exception.BusinessException;
import com.doctrace.rag.settings.AiRuntime;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

/** 图快照只负责本轮工具链。持久历史独立加载，避免写入图再被下一步重复注入。 */
@Component
public class AssistantContextManager {
    private final AssistantSessionMapper sessions;
    private final AssistantMessageMapper messages;
    private final AssistantSessionContextMapper contexts;
    private final ContextBudget budget;
    private final ObjectMapper json;

    public AssistantContextManager(AssistantSessionMapper sessions, AssistantMessageMapper messages,
                                   AssistantSessionContextMapper contexts, ContextBudget budget, ObjectMapper json) {
        this.sessions = sessions;
        this.messages = messages;
        this.contexts = contexts;
        this.budget = budget;
        this.json = json;
    }

    public ChatModel forSchedule(ChatModel model, Long session) {
        var snapshot = model instanceof AiRuntime live ? live.current() : null;
        return new ContextChatModel(snapshot == null ? model : snapshot.chat(),
                snapshot == null ? budget : snapshot.contextBudget(),
                new ConversationHistory(session, null, null, null, java.util.List.of(), json));
    }

    public ChatModel forRun(ChatModel model, Long user, Long session, boolean web) {
        if (sessions.selectByIdAndUserId(session, user) == null) throw new BusinessException("会话不存在");
        var row = contexts.selectBySessionId(session);
        var prior = CompactionCheckpoint.restore(row, json);
        // 混合会话的联网视图只读 CHAT，不能用过滤后的结果推进全会话游标。
        boolean isolated = web && prior != null && prior.mixed();
        if (isolated) prior = null;
        long after = prior == null ? 0 : row.getCompactSummaryRangeEndMessageId();
        var tail = messages.selectUncompressed(session, after);
        if (web && tail.stream().anyMatch(AssistantContextManager::privateMessage)) {
            isolated = true;
            tail = tail.stream().filter(item -> !privateMessage(item)).toList();
        }
        // 同时捕获模型与预算，流式输出和工具循环均沿用本轮快照。
        var snapshot = model instanceof AiRuntime live ? live.current() : null;
        return new ContextChatModel(snapshot == null ? model : snapshot.chat(),
                snapshot == null ? budget : snapshot.contextBudget(), new ConversationHistory(
                session, isolated ? null : contexts, row, prior, tail, json));
    }

    static boolean privateMessage(AssistantMessageEntity message) {
        return !"CHAT".equals(message.getToolMode());
    }
}
