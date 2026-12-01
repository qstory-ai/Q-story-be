package com.qstory.backend.childstory.dto;

import com.qstory.backend.childstory.entity.ChildReadingProgress;
import java.time.Instant;

/** completedAt은 한 번이라도 완독했으면 남는다. 다시 읽는 중이면 status는 IN_PROGRESS이고 completedAt은 그대로다. */
public record ReadingProgressResponse(
        String storyId, String sceneId, String status, Instant updatedAt, Instant completedAt) {

    public static ReadingProgressResponse of(ChildReadingProgress progress) {
        return new ReadingProgressResponse(
                progress.getStoryId(), progress.getSceneId(), progress.getStatus(),
                progress.getUpdatedAt(), progress.getCompletedAt());
    }
}
