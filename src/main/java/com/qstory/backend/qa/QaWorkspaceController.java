package com.qstory.backend.qa;

import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import static com.qstory.backend.qa.QaWorkspaceService.*;

@RestController
@RequestMapping("/v1/qa")
public class QaWorkspaceController {
    private final QaWorkspaceService service;
    public QaWorkspaceController(QaWorkspaceService service) { this.service = service; }
    @GetMapping("/checks") public List<Check> checks(@RequestParam String storyId) { return service.checks(storyId); }
    @PostMapping("/checks") public Check check(@RequestBody CheckRequest request) { return service.check(request); }
    @GetMapping("/issues") public Issues issues(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "") String storyId, @RequestParam(required = false) Status status) { return service.issues(page, storyId, status); }
    @GetMapping("/issues/{id}") public Issue issue(@PathVariable UUID id) { return service.issue(id); }
    /** 제보에 붙은 화면 캡처. QA 계정만 본다. */
    @GetMapping("/issues/{id}/screenshot") public org.springframework.http.ResponseEntity<byte[]> screenshot(@PathVariable UUID id) {
        var shot = service.screenshot(id);
        return org.springframework.http.ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(shot.contentType()))
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(shot.bytes());
    }
    @PostMapping("/issues") public Issue report(@RequestBody Report request) { return service.report(request); }
    @PatchMapping("/issues/{id}") public Issue review(@PathVariable UUID id, @RequestBody Review request) { return service.review(id, request); }
    @GetMapping("/screens") public Screens screens() { return service.screens(); }
    @PostMapping("/screens/visit") public void visit(@RequestBody Screen screen) { service.visit(screen); }
    @PostMapping("/screens/favorite") public void favorite(@RequestBody Favorite request) { service.favorite(request); }
}
