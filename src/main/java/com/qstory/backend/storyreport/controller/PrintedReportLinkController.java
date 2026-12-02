package com.qstory.backend.storyreport.controller;

import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.storyreport.service.PrintedReportLinkService;
import com.qstory.backend.storyreport.service.PrintedReportLinkService.Claim;
import com.qstory.backend.storyreport.service.PrintedReportLinkService.IssuedLink;
import com.qstory.backend.storyreport.service.PrintedReportLinkService.Preview;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class PrintedReportLinkController {
    private final PrintedReportLinkService service;
    private final CurrentUserResolver caller;

    public PrintedReportLinkController(PrintedReportLinkService service, CurrentUserResolver caller) {
        this.service = service;
        this.caller = caller;
    }

    @PostMapping("/v1/story-completions/{id}/parent-link")
    public ResponseEntity<IssuedLink> issue(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.issue(caller.requireRole(Role.TUTOR, Role.DIRECTOR), id));
    }

    @GetMapping("/v1/printed-reports/{token}")
    public ResponseEntity<Preview> preview(@PathVariable String token) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.preview(caller.requireRole(Role.PARENT), token));
    }

    @PostMapping("/v1/printed-reports/{token}/claim")
    public ResponseEntity<Preview> claim(@PathVariable String token, @RequestBody Claim input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.claim(caller.requireRole(Role.PARENT), token, input));
    }
}
