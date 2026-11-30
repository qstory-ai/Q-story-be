package com.qstory.backend.childstory.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.childstory.dto.CreateStoryActivityRequest;
import com.qstory.backend.childstory.dto.ReadingProgressResponse;
import com.qstory.backend.childstory.dto.StoryActivityResponse;
import com.qstory.backend.childstory.dto.UpdateReadingProgressRequest;
import com.qstory.backend.childstory.entity.ChildReadingProgress;
import com.qstory.backend.childstory.entity.ChildStoryActivity;
import com.qstory.backend.childstory.repository.ChildReadingProgressRepository;
import com.qstory.backend.childstory.repository.ChildStoryActivityRepository;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.story.StoryActivityType;
import com.qstory.backend.story.StoryAvailability;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.service.StoryRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 아이별 읽기 진행과 활동 기록. 둘 다 보호자가 자기 아이 것만 읽고 쓴다.
 * 남의 아이 id를 넣으면 아이가 없을 때와 똑같이 404로 답한다.
 */
@Service
public class ChildStoryService {

    static final int MAX_ID_LENGTH = 64;
    /** 활동 하나의 결과는 고른 답 몇 개와 짧은 문장 정도다. 넉넉히 잡아도 이 크기를 넘을 일이 없다. */
    static final int MAX_PAYLOAD_BYTES = 16 * 1024;
    static final int ACTIVITY_PAGE_SIZE = 50;

    private final ChildRepository childRepository;
    private final ChildReadingProgressRepository progressRepository;
    private final ChildStoryActivityRepository activityRepository;
    private final StoryRegistry storyRegistry;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public ChildStoryService(
            ChildRepository childRepository, ChildReadingProgressRepository progressRepository,
            ChildStoryActivityRepository activityRepository, StoryRegistry storyRegistry,
            ObjectMapper objectMapper) {
        this(childRepository, progressRepository, activityRepository, storyRegistry, objectMapper,
                Clock.systemUTC());
    }

    ChildStoryService(
            ChildRepository childRepository, ChildReadingProgressRepository progressRepository,
            ChildStoryActivityRepository activityRepository, StoryRegistry storyRegistry,
            ObjectMapper objectMapper, Clock clock) {
        this.childRepository = childRepository;
        this.progressRepository = progressRepository;
        this.activityRepository = activityRepository;
        this.storyRegistry = storyRegistry;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ReadingProgressResponse> listProgress(CurrentUser caller, UUID childId) {
        requireOwn(caller, childId);
        return progressRepository.findByChild_IdOrderByUpdatedAtDesc(childId).stream()
                .map(ReadingProgressResponse::of)
                .toList();
    }

    /**
     * 지금 위치를 덮어쓴다. 같은 요청을 다시 보내도 결과가 같다.
     * COMPLETED는 처음 한 번만 completedAt을 찍고, 그 뒤 IN_PROGRESS가 와도(다시 읽기) 지우지 않는다.
     */
    @Transactional
    public ReadingProgressResponse saveProgress(
            CurrentUser caller, UUID childId, String rawStoryId, UpdateReadingProgressRequest request) {
        Child child = requireOwn(caller, childId);
        String storyId = requireStory(rawStoryId);
        if (request == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "status가 필요해요.");
        }
        String status = requireStatus(request.status());
        String sceneId = optionalId(request.sceneId(), "sceneId 길이가 너무 길어요.");
        Instant now = clock.instant();

        ChildReadingProgress progress = progressRepository.findByChild_IdAndStoryId(childId, storyId)
                .orElseGet(() -> ChildReadingProgress.builder()
                        .child(child)
                        .storyId(storyId)
                        .startedAt(now)
                        .build());
        if (sceneId != null) {
            progress.setSceneId(sceneId);
        }
        progress.setStatus(status);
        progress.setUpdatedAt(now);
        if (ChildReadingProgress.COMPLETED.equals(status) && progress.getCompletedAt() == null) {
            progress.setCompletedAt(now);
        }
        return ReadingProgressResponse.of(progressRepository.save(progress));
    }

    @Transactional(readOnly = true)
    public List<StoryActivityResponse> listActivities(CurrentUser caller, UUID childId, String storyIdOrNull) {
        requireOwn(caller, childId);
        PageRequest page = PageRequest.of(0, ACTIVITY_PAGE_SIZE);
        String storyId = optionalId(storyIdOrNull, "storyId 길이가 너무 길어요.");
        List<ChildStoryActivity> rows = storyId == null
                ? activityRepository.findByChild_IdOrderByCreatedAtDesc(childId, page)
                : activityRepository.findByChild_IdAndStoryIdOrderByCreatedAtDesc(childId, storyId, page);
        return rows.stream().map(StoryActivityResponse::of).toList();
    }

    /** 이야기에 붙어 있지 않은 활동은 받지 않는다. 프런트가 목록(activities)에 없는 활동을 띄웠다는 뜻이기 때문이다. */
    @Transactional
    public StoryActivityResponse recordActivity(CurrentUser caller, UUID childId, CreateStoryActivityRequest request) {
        Child child = requireOwn(caller, childId);
        if (request == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "storyId와 activityType이 필요해요.");
        }
        String storyId = requireStory(request.storyId());
        StoryActivityType type = StoryActivityType.parse(request.activityType())
                .orElseThrow(() -> ApiException.contractError(
                        ErrorCode.VALIDATION_FAILED, "activityType이 올바르지 않아요."));
        if (!storyRegistry.get(storyId).catalog().activities().contains(type.name())) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "이 이야기에는 없는 활동이에요.");
        }
        Map<String, Object> payload = request.payload() == null ? Map.of() : request.payload();
        requirePayloadSize(payload);

        ChildStoryActivity saved = activityRepository.save(ChildStoryActivity.builder()
                .child(child)
                .storyId(storyId)
                .activityType(type.name())
                .payload(payload)
                .createdAt(clock.instant())
                .build());
        return StoryActivityResponse.of(saved);
    }

    private Child requireOwn(CurrentUser caller, UUID childId) {
        return childRepository.findByIdAndParent_Id(childId, caller.userId())
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "아이 프로필을 찾을 수 없어요.", 404));
    }

    /** 등록돼 있고 내려가지 않은 이야기만 받는다. 아무 문자열이나 쌓이는 것을 막는다. */
    private String requireStory(String raw) {
        String storyId = optionalId(raw, "storyId 길이가 너무 길어요.");
        if (storyId == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "storyId가 필요해요.");
        }
        StoryManifest story = storyRegistry.get(storyId);
        if (story == null || StoryAvailability.RETIRED.equals(story.availability())) {
            throw ApiException.contractError(ErrorCode.STORY_NOT_REGISTERED, "요청한 작품이 등록되어 있지 않아요.");
        }
        return storyId;
    }

    private static String requireStatus(String raw) {
        String status = raw == null ? "" : raw.trim();
        if (!ChildReadingProgress.IN_PROGRESS.equals(status) && !ChildReadingProgress.COMPLETED.equals(status)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "status는 IN_PROGRESS 또는 COMPLETED여야 해요.");
        }
        return status;
    }

    private static String optionalId(String raw, String tooLongMessage) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > MAX_ID_LENGTH) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, tooLongMessage);
        }
        return trimmed;
    }

    private void requirePayloadSize(Map<String, Object> payload) {
        int size;
        try {
            size = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8).length;
        } catch (JsonProcessingException error) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "payload를 읽을 수 없어요.");
        }
        if (size > MAX_PAYLOAD_BYTES) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "payload가 너무 커요.");
        }
    }
}
