package com.doctrace.rag.schedule;

import com.doctrace.rag.assistant.model.vo.message.AssistantMessageVO;
import com.doctrace.rag.assistant.service.AssistantConversationService;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.doctrace.rag.schedule.ScheduleService.*;

@RestController
@RequestMapping("/api/assistant/schedules")
public class ScheduleController {
    private final ScheduleService service;

    public ScheduleController(ScheduleService service) { this.service = service; }

    @GetMapping
    public List<Task> list() { return service.list(); }

    @PostMapping
    public void apply(@RequestBody Change change) { service.apply(change); }

    @PostMapping("/confirm")
    public void confirm(@RequestBody Confirmation input) { service.confirm(input); }

    @GetMapping("/{id}/runs")
    public List<Run> history(@PathVariable long id) { return service.history(id); }

    @GetMapping("/results/{id}")
    public AssistantMessageVO result(@PathVariable long id) {
        return AssistantConversationService.toMessageVO(service.result(id));
    }

    @GetMapping("/unread")
    public int unread() { return service.unread(); }

    @PostMapping("/{id}/read")
    public void read(@PathVariable long id, @RequestParam long through) { service.read(id, through); }
}
