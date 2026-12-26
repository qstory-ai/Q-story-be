package com.qstory.backend.story.repository;

import com.qstory.backend.story.FamilyOrigin;
import com.qstory.backend.story.ActionFamily;
import com.qstory.backend.story.Anchor;
import com.qstory.backend.story.CastEntry;
import com.qstory.backend.story.ConcernChoice;
import com.qstory.backend.story.StoryCatalogExtras;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.entity.StoryScene;
import com.qstory.backend.story.entity.Story;
import com.qstory.backend.story.entity.StoryActionFamily;
import com.qstory.backend.story.entity.StoryAnchor;
import com.qstory.backend.story.entity.StoryCast;
import com.qstory.backend.story.service.StoryAssetUrls;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** 네 개의 story-content JPA 리포지토리를 감싸서, 그 row들을 StoryRegistry가 캐싱하는 StoryManifest 도메인 형태로 조립한다. */
@Component
public class StoryContentRepository {

    private final StoryRepository storyRepository;
    private final StoryAnchorRepository anchorRepository;
    private final StoryActionFamilyRepository familyRepository;
    private final StoryCastRepository castRepository;
    private final StorySceneRepository sceneRepository;
    private final StoryAssetUrls assetUrls;

    public StoryContentRepository(
            StoryRepository storyRepository, StoryAnchorRepository anchorRepository,
            StoryActionFamilyRepository familyRepository, StoryCastRepository castRepository,
            StorySceneRepository sceneRepository, StoryAssetUrls assetUrls) {
        this.sceneRepository = sceneRepository;
        this.assetUrls = assetUrls;
        this.storyRepository = storyRepository;
        this.anchorRepository = anchorRepository;
        this.familyRepository = familyRepository;
        this.castRepository = castRepository;
    }

    public List<StoryManifest> loadAll() {
        List<StoryManifest> stories = new ArrayList<>();
        for (Story storyEntity : storyRepository.findAll()) {
            stories.add(toDomain(storyEntity));
        }
        return stories;
    }

    private StoryManifest toDomain(Story storyEntity) {
        Set<String> hidden = Set.copyOf(
                familyRepository.findHiddenFamilyIds(storyEntity.getId(), FamilyOrigin.LIVE_GENERATED));
        Map<String, List<ActionFamily>> familiesByAnchor =
                familyRepository.findAllByStoryIdWithAnchor(storyEntity.getId()).stream()
                        .filter(family -> !hidden.contains(family.getId()))
                        .collect(Collectors.groupingBy(
                                family -> family.getAnchor().getId(), LinkedHashMap::new,
                                Collectors.mapping(this::toDomain, Collectors.toUnmodifiableList())));
        Map<String, Anchor> anchors = new LinkedHashMap<>();
        for (StoryAnchor anchorEntity : anchorRepository.findByStory_Id(storyEntity.getId())) {
            anchors.put(anchorEntity.getId(),
                    toDomain(anchorEntity, familiesByAnchor.getOrDefault(anchorEntity.getId(), List.of())));
        }
        Map<String, CastEntry> cast = new LinkedHashMap<>();
        for (StoryCast castEntity : castRepository.findByStory_Id(storyEntity.getId())) {
            cast.put(castEntity.getCastTag(), toDomain(castEntity));
        }
        return new StoryManifest(
                storyEntity.getId(), storyEntity.getSlug(), storyEntity.getTitle(), storyEntity.getContentVersion(),
                storyEntity.getAvailability(), storyEntity.getRoutePromptVersion(),
                storyEntity.getRoutePolicyVersion(), storyEntity.getResponseTextNormalizationVersion(),
                anchors, storyEntity.getCastVersion(), cast, storyEntity.isRequiresEntitlement(),
                // 표지는 DB에 /story/<slug>/... 상대 경로로 남은 것이 있다. 독서 전 대화가 표지를 AI에 보낼 때
                // 상대 경로면 OpenRouter가 400을 돌려주므로 여기서 삽화 버킷 URL로 바꿔 둔다(카탈로그와 같은 규칙).
                assetUrls.forCover(storyEntity.getSlug(), storyEntity.getCoverImageUrl()), storyEntity.getDescription(), storyEntity.getCategory(),
                catalogOf(storyEntity), knowledgeBoundaries(storyEntity), storyEntity.getOpensAt());
    }

    private List<com.qstory.backend.story.StoryKnowledgeBoundary> knowledgeBoundaries(Story story) {
        if (story.getPackageExtras() == null
                || !(story.getPackageExtras().get("story") instanceof Map<?, ?> metadata)
                || !(metadata.get("knowledgeBoundaries") instanceof List<?> boundaries)) return List.of();
        List<com.qstory.backend.story.StoryKnowledgeBoundary> result = new ArrayList<>();
        for (Object value : boundaries) {
            if (value instanceof Map<?, ?> item && item.get("revealSceneId") instanceof String scene
                    && item.get("fact") instanceof String fact && !scene.isBlank() && !fact.isBlank()) {
                List<String> terms = item.get("hintTerms") instanceof List<?> list
                        ? list.stream().filter(String.class::isInstance).map(String.class::cast).filter(s -> !s.isBlank()).toList()
                        : List.of();
                result.add(new com.qstory.backend.story.StoryKnowledgeBoundary(scene, fact, terms));
            }
        }
        return List.copyOf(result);
    }

    private StoryCatalogExtras catalogOf(Story storyEntity) {
        List<StoryCatalogExtras.Chapter> chapters = new ArrayList<>();
        for (StoryScene scene : sceneRepository.findByStory_IdOrderBySequenceAsc(storyEntity.getId())) {
            chapters.add(new StoryCatalogExtras.Chapter(scene.getId(), chapters.size() + 1, scene.getTitle()));
        }
        return new StoryCatalogExtras(
                storyEntity.getAuthor(), storyEntity.getKeywords(), storyEntity.getActivities(), chapters);
    }

    private Anchor toDomain(StoryAnchor anchorEntity, List<ActionFamily> families) {
        ConcernChoice concernChoice = anchorEntity.getConcernChoiceFamilyIds() == null
                ? null
                : new ConcernChoice(anchorEntity.getConcernChoiceFamilyIds(), anchorEntity.getConcernChoiceResponseText());
        return new Anchor(
                anchorEntity.getSlot(), anchorEntity.getSceneId(), anchorEntity.getSummary(),
                anchorEntity.getPrimarySpeakerId(), anchorEntity.getAllowedSpeakerIds(), anchorEntity.getSttKeywords(),
                anchorEntity.getDefaultFallbackFamilyId(), anchorEntity.getDefaultRejoinAt(), concernChoice,
                anchorEntity.getForbiddenKnowledge(), families, anchorEntity.isLiveBranchGeneration(), anchorEntity.isConversationOnly());
    }

    private ActionFamily toDomain(StoryActionFamily familyEntity) {
        return new ActionFamily(
                familyEntity.getId(), familyEntity.getMeaning(), familyEntity.getAcknowledgementText(),
                familyEntity.getReportSummary(), familyEntity.getBridgeAudioId(), familyEntity.getBranchAssetId(),
                familyEntity.getRequiresPriorFamilyIds());
    }

    private CastEntry toDomain(StoryCast castEntity) {
        return new CastEntry(
                castEntity.getSpeakerId(), castEntity.getRole().toLowerCase(), castEntity.getDisplayName(),
                castEntity.getVoice(), castEntity.getProfile(), castEntity.getDirection(), castEntity.getSamePersonKey(),
                castEntity.isMainCharacter(), castEntity.getIntro());
    }
}
