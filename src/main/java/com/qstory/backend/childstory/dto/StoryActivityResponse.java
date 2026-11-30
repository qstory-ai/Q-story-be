package com.qstory.backend.childstory.dto;

import com.qstory.backend.childstory.entity.ChildStoryActivity;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record StoryActivityResponse(
        UUID id, String storyId, String activityType, Map<String, Object> payload, Instant createdAt) {

    public static StoryActivityResponse of(ChildStoryActivity activity) {
        return new StoryActivityResponse(
                activity.getId(), activity.getStoryId(), activity.getActivityType(),
                activity.getPayload(), activity.getCreatedAt());
    }
}
