package com.doctrace.rag.homepage;

import com.doctrace.rag.auth.CurrentUserService;
import com.doctrace.rag.common.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.doctrace.rag.homepage.HomepageService.*;

@RestController
@RequestMapping("/api")
public class HomepageController {
    private final CurrentUserService users;
    private final HomepageService service;

    public HomepageController(CurrentUserService users, HomepageService service) {
        this.users = users;
        this.service = service;
    }

    public record Change(@NotNull @PositiveOrZero Long revision, @Valid @NotNull Homepage config,
                         @Size(max = 200) String note) {}

    @GetMapping("/public/homepage")
    public ResponseEntity<ApiResponse<Published>> published(@RequestParam(defaultValue = "-1") long known) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(service.published(known)));
    }

    @GetMapping("/admin/homepage")
    public ApiResponse<Editor> editor() {
        users.requireSystemAdmin();
        return ApiResponse.success(service.editor());
    }

    @PutMapping("/admin/homepage/draft")
    public ApiResponse<Editor> draft(@Valid @RequestBody Change change) {
        var actor = users.requireSystemAdmin().userId();
        return ApiResponse.success(service.save(change.revision, change.config, null, actor, false));
    }

    @PostMapping("/admin/homepage/publish")
    public ApiResponse<Editor> publish(@Valid @RequestBody Change change) {
        var actor = users.requireSystemAdmin().userId();
        return ApiResponse.success(service.save(change.revision, change.config, change.note, actor, true));
    }

    @GetMapping("/admin/homepage/history")
    public ApiResponse<List<Version>> history(@RequestParam(required = false) Long before) {
        users.requireSystemAdmin();
        return ApiResponse.success(service.history(before == null ? Long.MAX_VALUE : before));
    }

    @GetMapping("/admin/homepage/history/{version}")
    public ApiResponse<Homepage> snapshot(@PathVariable long version) {
        users.requireSystemAdmin();
        return ApiResponse.success(service.snapshot(version));
    }

    @PostMapping("/admin/homepage/history/{version}/rollback")
    public ApiResponse<Editor> rollback(@PathVariable long version, @RequestParam long revision) {
        var actor = users.requireSystemAdmin().userId();
        return ApiResponse.success(service.rollback(revision, version, actor));
    }
}
