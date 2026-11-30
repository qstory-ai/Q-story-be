package com.qstory.backend.story;

import java.util.List;

/**
 * 서재 카드와 책 상세에만 쓰는 정보. 질문과 내레이션 파이프라인은 읽지 않는다.
 * activities는 {@link StoryActivityType}의 이름 가운데 이 이야기에 대본이 있는 것만 담는다.
 */
public record StoryCatalogExtras(
        String author, List<String> keywords, List<String> activities, List<Chapter> chapters) {

    public static final StoryCatalogExtras EMPTY = new StoryCatalogExtras(null, List.of(), List.of(), List.of());

    /** 장면 하나. 제목만 담고 본문은 담지 않는다. */
    public record Chapter(String sceneId, int number, String title) {}

    public StoryCatalogExtras {
        keywords = keywords == null ? List.of() : List.copyOf(keywords);
        activities = activities == null ? List.of() : List.copyOf(activities);
        chapters = chapters == null ? List.of() : List.copyOf(chapters);
    }
}
