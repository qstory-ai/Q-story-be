package com.qstory.backend.storyadmin.dto;

import com.qstory.backend.story.entity.Story;
import java.time.Instant;

/** STAFF 화면에 보이는 이야기 공개 설정. opensAt이 null이면 바로 열린 상태다. */
public record StoryAccessView(String storyId, boolean requiresEntitlement, Instant opensAt) {

    public static StoryAccessView of(Story story) {
        return new StoryAccessView(story.getId(), story.isRequiresEntitlement(), story.getOpensAt());
    }
}
