package com.qstory.backend.story.service;
import com.qstory.backend.story.StoryActivityType;
import com.qstory.backend.story.StoryCatalogExtras;
import com.qstory.backend.story.StoryManifest;

import com.qstory.backend.story.StoryAvailability;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.entitlement.service.EntitlementService;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.story.dto.StoryCatalogEntry;
import com.qstory.backend.story.repository.StoryRepository;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** StoryRegistry에 대한 공개 목록 조회/단건 조회로, 카탈로그 메타데이터로 축소된 형태다 (StoryCatalogEntry 참고). */
@Service
public class StoryCatalogService {
    private static final Logger log = LoggerFactory.getLogger(StoryCatalogService.class);

    private final StoryRegistry registry;
    private final EntitlementService entitlementService;
    private final StoryAssetUrls assetUrls;
    private final StoryRepository stories;

    public StoryCatalogService(
            StoryRegistry registry, EntitlementService entitlementService, StoryAssetUrls assetUrls,
            StoryRepository stories) {
        this.registry = registry;
        this.entitlementService = entitlementService;
        this.assetUrls = assetUrls;
        this.stories = stories;
    }

    /** 공개 메타데이터와 로그인한 보호자의 작품별 가정 체험권. 실제 본문은 get의 권한 검사로 보호한다. */
    public List<StoryCatalogEntry> list(CurrentUser callerOrNull) {
        Map<String, StoryRepository.CatalogStats> stats = stats();
        var homeStories = entitlementService.homeExperienceStoryIds(callerOrNull);
        var adventure = entitlementService.adventureOpens(callerOrNull);
        return registry.all().stream()
                .filter(story -> !StoryAvailability.RETIRED.equals(story.availability()))
                .map(story -> toEntry(story, stats.get(story.storyId()), homeStories.contains(story.storyId()),
                        adventure.get(story.storyId()), callerOrNull))
                .sorted(Comparator.comparing(StoryCatalogEntry::storyId))
                .toList();
    }

    /** callerOrNull은 익명 요청일 때 null이다 - 토큰 없이도 무료 데모에 접근할 수 있도록 하기 위해 필요하다. */
    public StoryCatalogEntry get(String storyId, CurrentUser callerOrNull) {
        StoryManifest story = registry.get(storyId);
        if (story == null || StoryAvailability.RETIRED.equals(story.availability())) {
            throw ApiException.contractError(ErrorCode.STORY_NOT_REGISTERED, "요청한 작품이 등록되어 있지 않아요.");
        }
        entitlementService.assertAccessible(story, callerOrNull);
        return toEntry(story, stats().get(storyId), entitlementService.homeExperienceStoryIds(callerOrNull).contains(storyId),
                entitlementService.adventureOpens(callerOrNull).get(storyId), callerOrNull);
    }

    /**
     * 인기(읽기 시작한 아이 수)와 서재에 올라온 때. 이야기마다 숫자 하나씩만 모아 오는 쿼리 한 번이다.
     * 정렬 값이 없어도 서재는 떠야 하므로 읽기에 실패하면 빈 값으로 넘어간다. 화면은 그때 가나다순을 쓴다.
     */
    private Map<String, StoryRepository.CatalogStats> stats() {
        Map<String, StoryRepository.CatalogStats> result = new HashMap<>();
        try {
            for (StoryRepository.CatalogStats row : stories.catalogStats()) result.put(row.getStoryId(), row);
        } catch (RuntimeException failure) {
            log.warn("story-catalog.stats-failed reason={}", failure.getClass().getSimpleName());
        }
        return result;
    }

    /**
     * 커버 이미지는 DB의 예전 public/ 경로가 아니라 삽화 버킷의 공개 URL로 내려간다(StoryAssetUrls.forCover).
     * adventureOpensOn은 모험대 이용권이 열린 보호자에게 이 이야기가 열리는 날이다. 있으면 공통 공개일 대신 쓴다.
     */
    private StoryCatalogEntry toEntry(StoryManifest story, StoryRepository.CatalogStats stats, boolean homeExperience,
            java.time.LocalDate adventureOpensOn, CurrentUser callerOrNull) {
        StoryCatalogExtras catalog = story.catalog();
        return new StoryCatalogEntry(
                story.storyId(), story.slug(), story.title(), story.availability(),
                story.contentVersion(), story.castVersion(),
                assetUrls.forCover(story.slug(), story.coverImageUrl()), story.description(), story.category(),
                story.requiresEntitlement(),
                catalog.author(), catalog.keywords(), catalog.chapters().size(), activitiesOf(catalog),
                stats == null ? null : stats.getPopularity(), stats == null ? null : stats.getPublishedAt(), homeExperience,
                adventureOpensOn == null ? story.opensAt() : entitlementService.adventureOpensAt(adventureOpensOn),
                adventureOpensOn != null,
                adventureOpensOn == null && entitlementService.adventureLocked(story.storyId(), callerOrNull));
    }

    /** 책 상세의 챕터 보기. 장면 제목만 내려가고 본문은 /content에서만 받는다. 404와 402는 단건 조회와 같다. */
    public List<StoryCatalogExtras.Chapter> chapters(String storyId, CurrentUser callerOrNull) {
        get(storyId, callerOrNull);
        return registry.get(storyId).catalog().chapters();
    }

    /** DB에 적힌 이름 가운데 지금 코드가 아는 활동만 내보낸다. 모르는 이름은 조용히 뺀다. */
    static StoryCatalogEntry.Activities activitiesOf(StoryCatalogExtras catalog) {
        List<StoryActivityType> types = catalog.activities().stream()
                .map(StoryActivityType::parse)
                .flatMap(Optional::stream)
                .distinct()
                .toList();
        return new StoryCatalogEntry.Activities(
                types.contains(StoryActivityType.PRE_READING),
                Arrays.stream(StoryActivityType.values())
                        .filter(type -> type.afterReadingSlug() != null && types.contains(type))
                        .map(StoryActivityType::afterReadingSlug)
                        .toList());
    }
}
