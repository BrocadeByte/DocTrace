package com.doctrace.rag.assistant.controller;

import com.doctrace.rag.assistant.generation.AssistantGenerationManager;
import com.doctrace.rag.assistant.model.dto.chat.AssistantChatRequest;
import com.doctrace.rag.assistant.model.dto.chat.AssistantResumeRequest;
import com.doctrace.rag.assistant.model.vo.chat.AssistantChatResponse;
import com.doctrace.rag.assistant.service.AssistantService;
import com.doctrace.rag.common.api.ApiResponse;
import com.doctrace.rag.common.log.OperationLog;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import com.doctrace.rag.engine.web.WebSearchService;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/assistant/chat")
public class AssistantChatController {
    private final AssistantService service;
    private final AssistantGenerationManager manager;
    private final WebSearchService web;

    @GetMapping("/capabilities")
    public ApiResponse<Map<String, Boolean>> capabilities() {
        return ApiResponse.success(Map.of("webSearch", web.available()));
    }

    public AssistantChatController(AssistantService service, AssistantGenerationManager manager, WebSearchService web) {
        this.web = web;
        this.service = service;
        this.manager = manager;
    }

    @PostMapping
    @OperationLog
    public ApiResponse<AssistantChatResponse> chat(@Valid @RequestBody AssistantChatRequest input) {
        return ApiResponse.success(manager.sync(() -> service.prepare(input)));
    }

    // 流式响应写出时浏览器可能已经离开，此时不能再写入 JSON 错误响应。
    @ExceptionHandler(java.io.IOException.class)
    public void onDisconnect(java.io.IOException error, jakarta.servlet.http.HttpServletResponse response)
            throws java.io.IOException {
        if (!response.isCommitted()) throw error;
    }

    @PostMapping(path="/stream", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    @OperationLog
    public SseEmitter streamChat(@Valid @RequestBody AssistantChatRequest input) {
        return manager.start(() -> service.prepare(input));
    }

    // 恢复图执行与重新订阅已有任务是两个独立操作。
    @PostMapping(path="/resume", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter resume(@Valid @RequestBody AssistantResumeRequest input) {
        return manager.start(() -> service.resume(input));
    }

    @GetMapping(path="/streams/{runId}", produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter reconnect(@PathVariable UUID runId) {
        return manager.reconnect(runId);
    }

    public record StopRequest(@NotNull Long sessionId, @NotNull UUID runId) {}

    @PostMapping("/stop")
    public ApiResponse<String> stop(@Valid @RequestBody StopRequest input) {
        return ApiResponse.success(manager.stop(input.sessionId(), input.runId()));
    }
}
