package com.qstory.backend.story.dto;

import java.util.List;

/**
 * 스토리의 공개 카탈로그 뷰 - 메타데이터만 담는다. anchors/action families/cast는 절대 담지 않는다:
 * 이들은 question/narration 파이프라인(StoryRegistryService 참고)에 의해 (storyId, anchorId,
 * sceneId) 단위로 점진적으로 해석되며, 처음부터 전부 노출되지 않는다.
 *
 * <p>author, keywords, chapterCount, activities는 서재 카드와 책 상세가 쓴다. author는 없으면 null,
 * keywords는 없으면 빈 목록이다.
 */
public record StoryCatalogEntry(
        String storyId, String slug, String title, String availability, String contentVersion, String castVersion,
        String coverImageUrl, String description, String category, boolean requiresEntitlement,
        String author, List<String> keywords, int chapterCount, Activities activities) {

    /**
     * 이 이야기에 붙은 아이 활동. preReading이 false면 상세에서 바로 읽기로 간다.
     * afterReading은 다 읽은 뒤 고를 수 있는 활동 이름(reporter, author, robot)이고 비면 독서 후 활동이 없다.
     */
    public record Activities(boolean preReading, List<String> afterReading) {}
}
