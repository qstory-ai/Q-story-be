package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ActivityContentServiceTest {
    private static ActivityContent row(String activity, String storyId, Map<String, Object> content) {
        var row = new ActivityContent();
        row.setActivity(activity); row.setStoryId(storyId); row.setContent(content);
        return row;
    }

    @Test void storyRowsOverrideDefaultsKeyByKeyEvenWhenReadFirst() {
        var merged = ActivityContentService.merge(List.of(
                row("COMMON", "SLEEP", Map.of("vars", Map.of("buddy", "두두", "hero", "단이"))),
                row("COMMON", null, Map.of("vars", Map.of("buddy", "로봇 친구", "hero", "주인공", "extra", "그대로"))),
                row("ROBOT", null, Map.of("labTag", "로봇 연구소", "questions", List.of("a", "b", "c"))),
                row("ROBOT", "SLEEP", Map.of("questions", List.of("x")))));
        assertThat(merged.get("COMMON")).isEqualTo(Map.of("vars", Map.of("buddy", "두두", "hero", "단이", "extra", "그대로")));
        // 배열은 합치지 않고 이야기 행의 값으로 통째로 바꾼다.
        assertThat(merged.get("ROBOT")).isEqualTo(Map.of("labTag", "로봇 연구소", "questions", List.of("x")));
    }

    @Test void readFailureFallsBackToEmptyContent() {
        var repository = mock(ActivityContentRepository.class);
        when(repository.findByStoryIdIsNullOrStoryId("SLEEP")).thenThrow(new IllegalStateException("db down"));
        assertThat(new ActivityContentService(repository).resolve("SLEEP")).isEmpty();
    }
}
