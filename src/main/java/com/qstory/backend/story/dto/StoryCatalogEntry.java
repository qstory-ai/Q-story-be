package com.qstory.backend.story.dto;

import java.time.Instant;
import java.util.List;

/**
 * 스토리의 공개 카탈로그 뷰 - 메타데이터만 담는다. anchors/action families/cast는 절대 담지 않는다:
 * 이들은 question/narration 파이프라인(StoryRegistryService 참고)에 의해 (storyId, anchorId,
 * sceneId) 단위로 점진적으로 해석되며, 처음부터 전부 노출되지 않는다.
 *
 * <p>author, keywords, chapterCount, activities는 서재 카드와 책 상세가 쓴다. author는 없으면 null,
 * keywords는 없으면 빈 목록이다.
 *
 * <p>popularity와 publishedAt은 서재의 인기순 · 최신순 정렬에 쓴다(db/schema/118).
 * popularity는 이 이야기를 읽기 시작한 아이 수, publishedAt은 서재에 처음 올라온 때다. 값을 못 읽으면 둘 다 null이다.
 * opensAt은 내용이 열리는 때다(db/schema/185). null이면 이미 열려 있다. 열리기 전에도 목록에는 보이고 화면이 공개일을 띄운다.
 * homeExperienceAvailable은 현재 보호자에게 수업 기록으로 열린 작품별 가정 체험권이며, requiresEntitlement는 그대로 유지한다.
 * adventurePass는 그림책 모험대 이용권으로 여는 이야기라는 뜻이다. 그때 opensAt은 그 가정의 그 주차 1일 차(0시 KST)다.
 * adventureLocked는 모험대 이야기인데 이 계정에 열린 이용권이 없다는 뜻이다. 전체 무료 개방 중이어도 화면은 잠가야 한다.
 */
public record StoryCatalogEntry(
        String storyId, String slug, String title, String availability, String contentVersion, String castVersion,
        String coverImageUrl, String description, String category, boolean requiresEntitlement,
        String author, List<String> keywords, int chapterCount, Activities activities,
        Long popularity, Instant publishedAt, boolean homeExperienceAvailable, Instant opensAt,
        boolean adventurePass, boolean adventureLocked) {

    /**
     * 이 이야기에 붙은 아이 활동. preReading이 false면 상세에서 바로 읽기로 간다.
     * afterReading은 다 읽은 뒤 고를 수 있는 활동 이름(reporter, author, robot)이고 비면 독서 후 활동이 없다.
     */
    public record Activities(boolean preReading, List<String> afterReading) {}
}
