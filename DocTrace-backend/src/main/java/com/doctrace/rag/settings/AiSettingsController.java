package com.doctrace.rag.settings;

import com.doctrace.rag.auth.CurrentUserService;
import com.doctrace.rag.common.api.ApiResponse;
import org.springframework.web.bind.annotation.*;
import static com.doctrace.rag.settings.AiSettings.*;

@RestController
@RequestMapping("/api/admin/ai-settings")
public class AiSettingsController {
    private final CurrentUserService users;
    private final AiRuntime runtime;

    public AiSettingsController(CurrentUserService users, AiRuntime runtime) {
        this.users = users;
        this.runtime = runtime;
    }

    @GetMapping
    public ApiResponse<Response> get() {
        users.requireSystemAdmin();
        return ApiResponse.success(runtime.view());
    }

    @PostMapping("/{section}/test")
    public ApiResponse<Response> test(@PathVariable Section section, @RequestBody Request input) {
        return ApiResponse.success(runtime.change(section, input, users.requireSystemAdmin().userId(), Action.TEST));
    }

    @PutMapping("/CONTEXT")
    public ApiResponse<Response> saveContext(@RequestBody ContextRequest input) {
        return ApiResponse.success(runtime.saveContext(input, users.requireSystemAdmin().userId()));
    }

    @PutMapping("/{section}")
    public ApiResponse<Response> save(@PathVariable Section section, @RequestBody Request input) {
        return ApiResponse.success(runtime.change(section, input, users.requireSystemAdmin().userId(), Action.SAVE));
    }

    @PostMapping("/{section}/reset")
    public ApiResponse<Response> reset(@PathVariable Section section, @RequestBody Request input) {
        return ApiResponse.success(runtime.change(section, input, users.requireSystemAdmin().userId(), Action.RESET));
    }
}
