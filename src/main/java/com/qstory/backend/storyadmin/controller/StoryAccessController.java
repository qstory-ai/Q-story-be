package com.qstory.backend.storyadmin.controller;

import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.storyadmin.dto.StoryAccessRequest;
import com.qstory.backend.storyadmin.dto.StoryAccessView;
import com.qstory.backend.storyadmin.service.StoryAccessService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** STAFF 전용. 이야기별 공개일과 이용권 잠금을 읽고 바꾼다(겨울방학 주차별 공개용). */
@Tag(name = "Story access", description = "Per-story opening date and entitlement lock")
@RestController
public class StoryAccessController {

    private final StoryAccessService accessService;
    private final CurrentUserResolver currentUserResolver;

    public StoryAccessController(StoryAccessService accessService, CurrentUserResolver currentUserResolver) {
        this.accessService = accessService;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "Read a story's opening date and entitlement lock")
    @GetMapping("/v1/admin/stories/{storyId}/access")
    public StoryAccessView access(@PathVariable String storyId) {
        currentUserResolver.requireRole(Role.STAFF);
        return accessService.get(storyId);
    }

    @Operation(summary = "Change a story's opening date and entitlement lock",
            description = "opensAt is ISO-8601 with an offset; null or empty opens the story now.")
    @PatchMapping("/v1/admin/stories/{storyId}/access")
    public StoryAccessView update(@PathVariable String storyId, @RequestBody StoryAccessRequest request) {
        CurrentUser caller = currentUserResolver.requireRole(Role.STAFF);
        return accessService.update(storyId, request, String.valueOf(caller.userId()));
    }
}
