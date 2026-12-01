package com.qstory.backend.childstory.controller;

import com.qstory.backend.childstory.dto.CreateStoryActivityRequest;
import com.qstory.backend.childstory.dto.ReadingProgressResponse;
import com.qstory.backend.childstory.dto.StoryActivityResponse;
import com.qstory.backend.childstory.dto.UpdateReadingProgressRequest;
import com.qstory.backend.childstory.service.ChildStoryService;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 아이별 읽기 진행과 독서 전후 활동 기록. 서재, 책 상세, 활동 화면이 쓴다. */
@Tag(name = "Child story", description = "Per-child reading progress and reading-activity records")
@RestController
@RequestMapping("/v1/parents/me/children/{childId}")
public class ChildStoryController {

    private final ChildStoryService service;
    private final CurrentUserResolver currentUserResolver;

    public ChildStoryController(ChildStoryService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "List a child's reading progress",
            description = "PARENT only, must own the child. One row per story, most recently read first.")
    @GetMapping("/reading-progress")
    public List<ReadingProgressResponse> listProgress(@PathVariable UUID childId) {
        return service.listProgress(currentUserResolver.requireRole(Role.PARENT), childId);
    }

    @Operation(summary = "Save where a child is in a story",
            description = "PARENT only, must own the child. Idempotent upsert. completedAt is set on the first "
                    + "COMPLETED and survives a later IN_PROGRESS (re-reading).")
    @PutMapping("/reading-progress/{storyId}")
    public ReadingProgressResponse saveProgress(
            @PathVariable UUID childId, @PathVariable String storyId,
            @RequestBody UpdateReadingProgressRequest request) {
        return service.saveProgress(currentUserResolver.requireRole(Role.PARENT), childId, storyId, request);
    }

    @Operation(summary = "List a child's reading-activity records",
            description = "PARENT only, must own the child. Newest first, at most 50. Optional storyId filter.")
    @GetMapping("/story-activities")
    public List<StoryActivityResponse> listActivities(
            @PathVariable UUID childId, @RequestParam(required = false) String storyId) {
        return service.listActivities(currentUserResolver.requireRole(Role.PARENT), childId, storyId);
    }

    @Operation(summary = "Record a finished reading activity",
            description = "PARENT only, must own the child. The activity must be one the story offers "
                    + "(GET /v1/stories activities). payload is at most 16KB of JSON.")
    @PostMapping("/story-activities")
    @ResponseStatus(HttpStatus.CREATED)
    public StoryActivityResponse recordActivity(
            @PathVariable UUID childId, @RequestBody CreateStoryActivityRequest request) {
        return service.recordActivity(currentUserResolver.requireRole(Role.PARENT), childId, request);
    }
}
