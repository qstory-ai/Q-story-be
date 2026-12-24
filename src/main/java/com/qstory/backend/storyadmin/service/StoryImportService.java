package com.qstory.backend.storyadmin.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.choicecopy.ChoiceCopyVariant;
import com.qstory.backend.choicecopy.service.ChoiceCopyRegistry;
import com.qstory.backend.story.FamilyOrigin;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.storyadmin.util.JacksonConversion;
import com.qstory.backend.story.entity.PersonaRelationship;
import com.qstory.backend.story.entity.Story;
import com.qstory.backend.story.entity.StoryActionFamily;
import com.qstory.backend.story.entity.StoryAnchor;
import com.qstory.backend.story.entity.StoryCast;
import com.qstory.backend.story.entity.StoryFallbackSegment;
import com.qstory.backend.story.entity.StoryPersona;
import com.qstory.backend.story.entity.StoryScene;
import com.qstory.backend.story.entity.StorySegment;
import com.qstory.backend.story.repository.StoryActionFamilyRepository;
import com.qstory.backend.story.repository.StoryAnchorRepository;
import com.qstory.backend.story.repository.StoryPersonaRepository;
import com.qstory.backend.story.AssetCategory;
import com.qstory.backend.story.entity.StoryAsset;
import com.qstory.backend.story.entity.RoutePrompt;
import com.qstory.backend.story.entity.StoryVisualReferencePack;
import com.qstory.backend.story.repository.RoutePromptRepository;
import com.qstory.backend.story.repository.StoryVisualReferencePackRepository;
import com.qstory.backend.story.RevisionOperation;
import com.qstory.backend.story.RevisionTarget;
import com.qstory.backend.story.VisualReferenceKind;
import com.qstory.backend.story.service.RoutePromptService;
import com.qstory.backend.story.repository.StoryAssetRepository;
import com.qstory.backend.story.repository.StoryCastRepository;
import com.qstory.backend.story.repository.StoryFallbackSegmentRepository;
import com.qstory.backend.story.repository.StoryRepository;
import com.qstory.backend.story.repository.StorySceneRepository;
import com.qstory.backend.story.repository.StorySegmentRepository;
import com.qstory.backend.story.service.CompanionPersonaRegistry;
import com.qstory.backend.story.service.StoryContentAssemblyService;
import com.qstory.backend.story.service.StoryRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * fe/q-story-web의 generate-story-package.mjs가 만들어낸, 이미 컴파일되고 이미 QA 검증까지 끝난
 * 결과물(generated-story-content.json + story-package.generated.json을 FE의
 * import-story-to-backend.mjs 스크립트가 하나의 본문으로 함께 전송한 것)을 이 백엔드의 Postgres
 * 스키마에 임포트한다. 이 백엔드는 프론트엔드 레포의 빌드 출력물에 파일시스템으로 접근할 수 없으므로,
 * 이 HTTP 임포트가 컴파일된 콘텐츠를 서로 분리된 두 레포 사이에서 옮기는 유일한 경로다. 이것이 스토리
 * 콘텐츠의 유일한 쓰기 경로다 - 별도의 시더(seeder)는 없으며, 어떤 스토리 id에 대한 최초 임포트가
 * 해당 행을 생성함과 동시에 채워 넣는다.
 *
 * <p>모든 임포트는 대상 스토리의 anchor/action-family(그리고 그 choice-copy variant들)/cast/
 * scene/segment 전체를 삭제 후 재삽입하는 방식이다(diff/upsert 방식이 아니다) - 현재의
 * 단일 스토리 규모에서는 이 방식이 단순하고 안전하다. 각 fallback 응답 자체의 필드
 * (requiresFamilyId/rejoinSlot/rejoinTarget)는, 방금 새로 재생성된 StoryActionFamily 행에
 * 대해 2차 패스에서 설정된다. fallback 콘텐츠(generatedContent.fallbacks)는 위쪽의
 * route-context 기반으로 작성된 family 행들과 같은 payload로 전송되지만, 서로 독립적인 키로
 * 구분되기 때문이다.
 */
@Service
public class StoryImportService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(StoryImportService.class);

    private final ObjectMapper objectMapper;
    private final StoryRepository storyRepository;
    private final StoryAnchorRepository anchorRepository;
    private final StoryActionFamilyRepository familyRepository;
    private final StoryCastRepository castRepository;
    private final StoryAssetRepository assetRepository;
    private final RoutePromptRepository routePromptRepository;
    private final StoryVisualReferencePackRepository visualReferencePackRepository;
    private final RoutePromptService routePromptService;
    private final StoryRevisionService revisionService;
    private final StorySceneRepository sceneRepository;
    private final StorySegmentRepository segmentRepository;
    private final StoryFallbackSegmentRepository fallbackSegmentRepository;
    private final StoryRegistry storyRegistry;
    private final ChoiceCopyRegistry choiceCopyRegistry;
    private final StoryContentAssemblyService assemblyService;
    private final StoryPersonaRepository personaRepository;
    private final CompanionPersonaRegistry personaRegistry;

    public StoryImportService(
            ObjectMapper objectMapper, StoryRepository storyRepository,
            StoryAnchorRepository anchorRepository, StoryActionFamilyRepository familyRepository,
            StoryCastRepository castRepository, StoryAssetRepository assetRepository,
            RoutePromptRepository routePromptRepository,
            StoryVisualReferencePackRepository visualReferencePackRepository, RoutePromptService routePromptService,
            StoryRevisionService revisionService,
            StorySceneRepository sceneRepository, StorySegmentRepository segmentRepository,
            StoryFallbackSegmentRepository fallbackSegmentRepository,
            StoryRegistry storyRegistry, ChoiceCopyRegistry choiceCopyRegistry,
            StoryContentAssemblyService assemblyService,
            StoryPersonaRepository personaRepository,
            CompanionPersonaRegistry personaRegistry) {
        this.objectMapper = objectMapper;
        this.storyRepository = storyRepository;
        this.anchorRepository = anchorRepository;
        this.familyRepository = familyRepository;
        this.castRepository = castRepository;
        this.assetRepository = assetRepository;
        this.routePromptRepository = routePromptRepository;
        this.visualReferencePackRepository = visualReferencePackRepository;
        this.routePromptService = routePromptService;
        this.revisionService = revisionService;
        this.sceneRepository = sceneRepository;
        this.segmentRepository = segmentRepository;
        this.fallbackSegmentRepository = fallbackSegmentRepository;
        this.storyRegistry = storyRegistry;
        this.choiceCopyRegistry = choiceCopyRegistry;
        this.assemblyService = assemblyService;
        this.personaRepository = personaRepository;
        this.personaRegistry = personaRegistry;
    }

    public record ImportResult(
            String storyId, int scenesImported, int segmentsImported, int fallbacksImported,
            int fallbackSegmentsImported, int assetsImported) {}

    /**
     * story.yaml의 access 블록. 블록이 있으면 이용권 필요 여부와 공개일을 둘 다 그 값으로 맞춘다(opensAt이 없으면 null).
     * 블록이 없으면 손대지 않는다. 그래서 access를 안 쓰는 예전 이야기(HG 등)는 관리자가 정한 값이 그대로 남는다.
     */
    static void applyAccess(Story story, JsonNode access) {
        if (access == null || access.isMissingNode() || access.isNull()) return;
        if (!access.isObject()) throw invalidAccess();
        JsonNode requires = access.path("requiresEntitlement");
        if (!requires.isMissingNode() && !requires.isBoolean()) {
            throw invalidAccess();
        }
        story.setRequiresEntitlement(requires.asBoolean(false));
        JsonNode opensAt = access.path("opensAt");
        if (opensAt.isMissingNode() || opensAt.isNull()) {
            story.setOpensAt(null);
        } else {
            try {
                story.setOpensAt(java.time.OffsetDateTime.parse(opensAt.asText()).toInstant());
            } catch (java.time.format.DateTimeParseException e) {
                throw invalidAccess();
            }
        }
    }

    /** access 값이 틀린 경우. opensAt은 2027-01-04T00:00:00+09:00처럼 시간대가 붙어야 한다. */
    private static ApiException invalidAccess() {
        return ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "story.yaml의 access 값이 올바르지 않아요.");
    }

    @Transactional
    public ImportResult importStory(JsonNode body) {
        JsonNode generatedContent = requireObject(body, "generatedContent");
        JsonNode packageData = requireObject(body, "packageData");
        JsonNode storyNode = requireObject(packageData, "story");
        JsonNode routeContext = requireObject(packageData, "routeContext");
        JsonNode cast = requireObject(packageData, "cast");

        String storyId = requireText(generatedContent.path("story"), "id");
        Story story = storyRepository.findById(storyId).orElseGet(() -> Story.builder().id(storyId).build());
        story.setSlug(requireText(storyNode, "slug"));
        story.setTitle(requireText(storyNode, "title"));
        story.setContentVersion(requireText(storyNode, "contentVersion"));
        story.setAvailability(requireText(storyNode, "availability"));
        story.setRoutePromptVersion(requireText(routeContext, "routePromptVersion"));
        story.setRoutePolicyVersion(requireText(routeContext, "routePolicyVersion"));
        story.setResponseTextNormalizationVersion(requireText(routeContext, "responseTextNormalizationVersion"));
        story.setCastVersion(requireText(cast, "castVersion"));
        // 서재 최신순 정렬 기준(db/schema/118). 처음 올라온 때만 적고 다시 임포트해도 그대로 둔다.
        if (story.getPublishedAt() == null) story.setPublishedAt(java.time.Instant.now());
        applyAccess(story, storyNode.path("access"));

        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("source", toMap(generatedContent.path("source")));
        // 아직 전용 테이블이 없는 story.yaml 필드들(targetAge/immutableEvents/forbiddenElements) -
        // StoryContentAssemblyService가 자신이 소유한 DB의 실시간 필드들로 이 위에 덧씌운다.
        extras.put("story", toMap(storyNode));
        extras.put("reportCopy", toMap(packageData.path("reportCopy")));
        extras.put("release", toMap(packageData.path("release")));
        extras.put("evaluation", toMap(packageData.path("evaluation")));
        // 런타임 데이터가 아니라 저작(authoring) 메타데이터이므로, 아무도 조회하지 않을 전용
        // 테이블을 만드는 대신 위의 세 항목과 함께 extras에 실어 보낸다 - 그래도 어쨌든 지금은
        // DB 안에 있다.
        extras.put("qaContract", toMap(packageData.path("qaContract")));
        extras.put("references", toMap(packageData.path("references")));
        story.setPackageExtras(extras);
        story = storyRepository.save(story);

        // LiveBranchExecutionWorker가 사람 검수 없이 실시간으로 커밋한 origin=LIVE_GENERATED
        // family(그리고 그 fallback segment/삽화 asset)는 재임포트가 절대 건드리면 안 된다. 그래서
        // anchor를 delete-cascade하지 않고 id로 업서트(save()가 동일 id 행을 병합-갱신)하며, family는
        // origin=AUTHORED인 것만 먼저 지운 뒤 이 페이로드의 family로 새로 채운다.
        List<String> existingAnchorIds = anchorRepository.findByStory_Id(storyId).stream()
                .map(StoryAnchor::getId)
                .toList();
        if (!existingAnchorIds.isEmpty()) {
            familyRepository.deleteByAnchor_IdInAndOrigin(existingAnchorIds, FamilyOrigin.AUTHORED);
            familyRepository.flush();
        }
        // 원고 개편으로 질문 지점이 줄면(2026-12 헨젤과 그레텔 40쪽판: HG-Q-C 삭제) 업서트만으로는 옛 앵커가
        // DB에 남아 앱 문맥과 AI 프롬프트에 계속 실린다. 이 페이로드에 없는 앵커는 거기 달린 LIVE family와
        // fallback segment까지 지운다(그 삽화 asset은 아래 asset 정리가 함께 지운다). 세션 기록은 앵커 id를
        // 문자열로만 들고 있어 옛 기록과 리포트는 그대로 남는다.
        Set<String> payloadAnchorIds = new java.util.HashSet<>();
        routeContext.path("anchors").fieldNames().forEachRemaining(payloadAnchorIds::add);
        List<String> retiredAnchorIds = existingAnchorIds.stream()
                .filter(anchorId -> !payloadAnchorIds.contains(anchorId))
                .toList();
        for (String anchorId : retiredAnchorIds) {
            for (StoryActionFamily family : familyRepository.findByAnchor_IdOrderByDisplayOrderAsc(anchorId)) {
                fallbackSegmentRepository.deleteAll(
                        fallbackSegmentRepository.findByFamily_IdOrderByDisplayOrderAsc(family.getId()));
                familyRepository.delete(family);
            }
            log.warn("story-import.retired-anchor storyId={} anchorId={}", storyId, anchorId);
            anchorRepository.deleteById(anchorId);
        }
        if (!retiredAnchorIds.isEmpty()) {
            familyRepository.flush();
            anchorRepository.flush();
        }
        // 다만 LIVE family도 콘텐츠가 바뀌어 돌아갈 앵커가 사라지면 보존할 가치가 없다 - 앱은 갈 곳
        // 없는 분기 하나 때문에 이야기 전체를 열지 못한다(2026-10-21 운영: 7화 앵커가
        // HG-F07-DEMONSTRATION → HG-F07-KEYS-TAKEN으로 바뀐 뒤 남은 LIVE_C_*). 이 페이로드의 anchor
        // segment에 없는 곳으로 돌아가는 LIVE family와 그 fallback segment는 지우고, 그 삽화 asset은
        // 아래 asset 정리가 함께 지운다(liveGeneratedFamilyIds를 이 삭제 뒤에 읽으므로).
        Set<String> anchorSegmentIds = anchorSegmentIds(generatedContent);
        List<StoryActionFamily> staleLiveFamilies = familyRepository
                .findByAnchor_Story_IdAndOrigin(storyId, FamilyOrigin.LIVE_GENERATED).stream()
                .filter(family -> family.getRejoinTarget() != null
                        && !family.getRejoinTarget().isBlank()
                        && !anchorSegmentIds.contains(family.getRejoinTarget()))
                .toList();
        for (StoryActionFamily family : staleLiveFamilies) {
            log.warn("story-import.stale-live-family storyId={} familyId={} rejoinTarget={}",
                    storyId, family.getId(), family.getRejoinTarget());
            fallbackSegmentRepository.deleteAll(
                    fallbackSegmentRepository.findByFamily_IdOrderByDisplayOrderAsc(family.getId()));
            familyRepository.delete(family);
        }
        if (!staleLiveFamilies.isEmpty()) {
            familyRepository.flush();
        }
        importAnchors(routeContext, story);

        castRepository.deleteAll(castRepository.findByStory_Id(storyId));
        // 재삽입 전에 flush(): 하나의 트랜잭션 안에서 Hibernate는 모든 INSERT를 모든 DELETE보다
        // 앞에 실행하는데, StoryCast는 생성된 UUID 키에 더해 비즈니스 유니크 키(story_id, cast_tag)까지
        // 가져서 새 행이 아직 삭제되지 않은 기존 행과 그 제약 조건에서 충돌한다. 할당된 문자열 id를
        // 쓰는 엔티티들은 재임포트 시 삽입이 아니라 병합(merge)되므로 이 문제가 없다.
        castRepository.flush();
        importCast(cast, story);

        // asset은 family처럼 origin 컬럼이 없으므로(StoryAsset.familyId는 조인이 아니라 평범한
        // 문자열 컬럼), LIVE_GENERATED family에 속한 삽화(BRANCH_ART, familyId로 연결됨)만 골라
        // 삭제 대상에서 뺀다 - 그 외 asset(SCENE_ART/BRANCH_ART/BRIDGE/NARRATION)은 전부 지우고 이
        // 페이로드로 다시 채운다. 재삽입 전에 flush하는 이유는 위 cast와 동일하다(identity 키 +
        // 비즈니스 유니크 키 (story_id, slug)).
        Set<String> liveGeneratedFamilyIds = familyRepository
                .findByAnchor_Story_IdAndOrigin(storyId, FamilyOrigin.LIVE_GENERATED).stream()
                .map(StoryActionFamily::getId)
                .collect(Collectors.toSet());
        List<StoryAsset> assetsToDelete = assetRepository.findByStory_IdOrderBySlugAsc(storyId).stream()
                .filter(asset -> asset.getFamilyId() == null || !liveGeneratedFamilyIds.contains(asset.getFamilyId()))
                .toList();
        assetRepository.deleteAll(assetsToDelete);
        assetRepository.flush();
        int assetCount = importAssets(packageData.path("assets"), story);
        importRoutePrompt(packageData.path("prompt"));
        // visualReferencePacks/personas는 프론트 파이프라인이 아직 보내지 않는 페이로드도 있을 수 있어,
        // 없으면 조용히 건너뛰고 기존(시드 마이그레이션) 행을 그대로 둔다. 함께 실려 오는
        // discussionBank/visualProvenance/languageRules는 런타임이 읽지 않는 저작 문서라 DB에 넣지 않는다.
        importVisualReferencePacks(packageData.path("visualReferencePacks"), story);
        importPersonas(packageData.path("personas"), cast, story);

        // DB 레벨의 ON DELETE CASCADE(StorySegment 참고)가 scene segment 행들을 자동으로
        // 삭제하므로, 여기서 따로 로드해서 삭제할 필요가 없다. fallback segment는 그 소유자인
        // StoryActionFamily가 임포트 시 삭제되지 않으므로, 아래에서 family 단위로 별도 처리한다.
        sceneRepository.deleteAll(sceneRepository.findByStory_IdOrderBySequenceAsc(storyId));

        int sceneCount = 0;
        int segmentCount = 0;
        int sequence = 0;
        for (JsonNode sceneNode : generatedContent.path("scenes")) {
            StoryScene draftScene = StoryScene.builder()
                    .id(requireText(sceneNode, "id"))
                    .story(story)
                    .title(sceneNode.path("title").asText(""))
                    .sequence(sequence++)
                    .checkpointId(sceneNode.path("checkpointId").asText(""))
                    .build();
            // save()는 수동으로 할당된 @Id를 가진 엔티티에 대해서는 persist가 아니라 merge를
            // 수행하며, 이때 (원본과는) 다른 관리 인스턴스를 반환한다 - 아래의 segment들은 draft
            // 인스턴스가 아니라 이 반환된 인스턴스를 참조해야 한다. 그렇지 않으면 Hibernate가
            // FK가 transient 객체를 가리키는 것으로 인식한다.
            StoryScene scene = sceneRepository.save(draftScene);
            sceneCount++;
            segmentCount += importSegments(sceneNode.path("segments"), segments ->
                    segmentRepository.save(StorySegment.builder()
                            .scene(scene)
                            .displayOrder(segments.order())
                            .kind(segments.kind())
                            .branchPoint(segments.isBranchPoint())
                            .payload(segments.payload())
                            // 임포트는 콘텐츠 파일과 그로부터 렌더링된 오디오를 함께 전송하므로,
                            // 이 시점의 녹음은 정확히 이 대사와 일치한다. 이후 모든 비교는 이 값을
                            // 기준으로 어떤 것을 다시 녹음해야 하는지 판단한다.
                            .narrationText(
                                    "utterance".equals(segments.kind())
                                            ? (String) segments.payload().get("text")
                                            : null)
                            .build()));
        }

        // 아래 루프가 fallback마다 한 번씩 findById를 호출하지 않도록, 참조되는 family id를
        // 전부 모아 한 번에 조회해 맵으로 준비해 둔다.
        List<String> fallbackFamilyIds = new ArrayList<>();
        generatedContent.path("fallbacks").forEach(fallbackNode -> fallbackFamilyIds.add(requireText(fallbackNode, "id")));
        Map<String, StoryActionFamily> familiesById = new LinkedHashMap<>();
        familyRepository.findAllById(fallbackFamilyIds).forEach(family -> familiesById.put(family.getId(), family));

        int fallbackCount = 0;
        int fallbackSegmentCount = 0;
        for (JsonNode fallbackNode : generatedContent.path("fallbacks")) {
            JsonNode rejoin = fallbackNode.path("rejoin");
            JsonNode requires = fallbackNode.path("requires");
            String familyId = requireText(fallbackNode, "id");
            StoryActionFamily family = familiesById.get(familyId);
            if (family == null) {
                throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "요청 형식이 올바르지 않아요.");
            }
            family.setRequiresFamilyId(requires.isTextual() ? requires.asText() : null);
            family.setRejoinSlot(rejoin.path("slot").asText(""));
            family.setRejoinTarget(rejoin.path("target").asText(""));
            familyRepository.save(family);
            fallbackCount++;
            // AUTHORED family는 위에서 삭제 후 재생성되어 보통은 no-op이지만, 오래된 segment가
            // 조용히 남지 않도록 방어적으로 지운다.
            fallbackSegmentRepository.deleteAll(fallbackSegmentRepository.findByFamily_IdOrderByDisplayOrderAsc(familyId));
            fallbackSegmentCount += importSegments(fallbackNode.path("segments"), segments ->
                    fallbackSegmentRepository.save(StoryFallbackSegment.builder()
                            .family(family)
                            .displayOrder(segments.order())
                            .kind(segments.kind())
                            .branchPoint(segments.isBranchPoint())
                            .payload(segments.payload())
                            .build()));
        }

        // storyRegistry/choiceCopyRegistry는 assemblyService보다 먼저 reload되어야 한다.
        // assemblyService는 storyRegistry.get()을 통해 각 scene의 routeContext/cast JSON을
        // 구성하기 때문이다.
        storyRegistry.reload();
        choiceCopyRegistry.reload();
        personaRegistry.reload();
        assemblyService.reload();
        // 파이프라인 임포트는 스토리 전체를 교체하므로, 이력에는 작성자 없이 하나의 항목으로
        // 남는다 - 그렇지 않으면 이력만 봐서는 임포트가 마치 아무 일도 없었던 것처럼 보이게 된다.
        revisionService.record(
                storyId, RevisionTarget.SCENE, storyId, RevisionOperation.IMPORT,
                null,
                Map.of("scenes", sceneCount, "segments", segmentCount, "fallbacks", fallbackCount,
                        "assets", assetCount, "contentVersion", story.getContentVersion()),
                null,
                "content:import");
        return new ImportResult(
                storyId, sceneCount, segmentCount, fallbackCount, fallbackSegmentCount, assetCount);
    }

    private void importAnchors(JsonNode routeContext, Story story) {
        var anchorsNode = routeContext.path("anchors");
        var fieldNames = anchorsNode.fieldNames();
        while (fieldNames.hasNext()) {
            String anchorId = fieldNames.next();
            JsonNode anchorNode = anchorsNode.path(anchorId);
            JsonNode concernChoice = anchorNode.path("concernChoice");
            StoryAnchor anchor = anchorRepository.save(StoryAnchor.builder()
                    .id(anchorId)
                    .story(story)
                    .slot(requireText(anchorNode, "slot"))
                    .sceneId(requireText(anchorNode, "sceneId"))
                    .summary(requireText(anchorNode, "summary"))
                    .primarySpeakerId(requireText(anchorNode, "primarySpeakerId"))
                    .allowedSpeakerIds(toStringList(anchorNode.path("allowedSpeakerIds")))
                    .sttKeywords(toStringList(anchorNode.path("sttKeywords")))
                    .defaultFallbackFamilyId(optionalText(anchorNode, "defaultFallbackFamilyId"))
                    .defaultRejoinAt(requireText(anchorNode, "defaultRejoinAt"))
                    .forbiddenKnowledge(toStringList(anchorNode.path("forbiddenKnowledge")))
                    .concernChoiceFamilyIds(concernChoice.isMissingNode() ? null : toStringList(concernChoice.path("familyIds")))
                    .concernChoiceResponseText(concernChoice.isMissingNode() ? null : concernChoice.path("responseText").asText(null))
                    .liveBranchGeneration(anchorNode.path("liveBranchGeneration").asBoolean(true))
                    .conversationOnly(anchorNode.path("conversationOnly").asBoolean(false))
                    .build());

            int order = 0;
            for (JsonNode familyNode : anchorNode.path("actionFamilies")) {
                familyRepository.save(StoryActionFamily.builder()
                        .id(requireText(familyNode, "id"))
                        .anchor(anchor)
                        .meaning(requireText(familyNode, "meaning"))
                        .acknowledgementText(requireText(familyNode, "acknowledgementText"))
                        .reportSummary(requireText(familyNode, "reportSummary"))
                        .bridgeAudioId(requireText(familyNode, "bridgeAudioId"))
                        .branchAssetId(requireText(familyNode, "branchAssetId"))
                        .requiresPriorFamilyIds(toStringList(familyNode.path("requiresPriorFamilyIds")))
                        .displayOrder(order++)
                        .choiceCopyVariants(toChoiceCopyVariants(familyNode.path("choiceCopyVariants")))
                        .build());
            }
        }
    }

    private void importCast(JsonNode cast, Story story) {
        var speakersNode = cast.path("speakers");
        var fieldNames = speakersNode.fieldNames();
        while (fieldNames.hasNext()) {
            String castTag = fieldNames.next();
            JsonNode speakerNode = speakersNode.path(castTag);
            castRepository.save(StoryCast.builder()
                    .story(story)
                    .castTag(castTag)
                    .speakerId(requireText(speakerNode, "speakerId"))
                    .role(requireText(speakerNode, "role").toUpperCase())
                    .displayName(requireText(speakerNode, "displayName"))
                    .voice(requireText(speakerNode, "voice"))
                    .profile(requireText(speakerNode, "profile"))
                    .direction(requireText(speakerNode, "direction"))
                    .samePersonKey(optionalText(speakerNode, "samePersonKey"))
                    .mainCharacter(speakerNode.path("mainCharacter").asBoolean(false))
                    .intro(castIntro(speakerNode))
                    .build());
        }
    }

    /** 인물 한 줄 소개(117). 없으면 null. 80자를 넘으면 묶음이 잘못된 것이라 임포트를 멈춘다. */
    private String castIntro(JsonNode speakerNode) {
        String intro = optionalText(speakerNode, "intro");
        if (intro == null || intro.isBlank()) return null;
        if (intro.strip().length() > 80) {
            throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "인물 소개는 80자 이내로 적어 주세요.");
        }
        return intro.strip();
    }

    private int importAssets(JsonNode assets, Story story) {
        if (!assets.isArray()) {
            throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "요청 형식이 올바르지 않아요.");
        }
        for (JsonNode asset : assets) {
            JsonNode panel = asset.path("panel");
            assetRepository.save(StoryAsset.builder()
                    .story(story)
                    .slug(requireText(asset, "slug"))
                    .category(AssetCategory.valueOf(requireText(asset, "category")))
                    .file(requireText(asset, "file"))
                    .integrity(requireText(asset, "integrity"))
                    .familyId(optionalText(asset, "familyId"))
                    .panel(panel.isMissingNode() || panel.isNull() ? null : panel.asInt())
                    .build());
        }
        return assets.size();
    }

    /**
     * 스토리 단위가 아니라 버전 단위로 upsert된다: 여러 스토리가 동일한 정책을 참조할 수 있기 때문이다.
     *
     * <p>system/instruction 텍스트는 런타임이 읽지 않지만 route_prompt의 NOT NULL 칸이라 그대로 저장한다.
     * 옛 질문 라우팅의 단계별 프롬프트(prompt.stages)는 이제 아무도 읽지 않아 페이로드에 있어도 무시한다.
     */
    private void importRoutePrompt(JsonNode prompt) {
        if (!prompt.isObject()) {
            throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "요청 형식이 올바르지 않아요.");
        }
        String version = requireText(prompt, "version");
        RoutePrompt row = routePromptRepository.findByVersion(version)
                .orElseGet(() -> RoutePrompt.builder().version(version).build());
        row.setSystemText(joinLines(prompt.path("system")));
        row.setInstructionText(joinLines(prompt.path("instruction")));
        routePromptRepository.save(row);
        // 기존 버전을 다시 임포트하는 것이 정책을 그 자리에서 수정하는 방법이다 - 이 호출이 없으면
        // 재시작 전까지는 버전별 캐시에서 계속 이전 텍스트가 서빙된다.
        routePromptService.invalidate(version);
    }

    /**
     * StoryVisualReferencePack(§4) - 콘텐츠 빌드 파이프라인이 아직 이 섹션을 만들어 보내지 않을 수
     * 있으므로 없으면 조용히 건너뛰고 시드 마이그레이션이 채운 행을 그대로
     * 둔다. 기대하는 모양: {@code packageData.visualReferencePacks = [{id, kind, label, immutableFacts: string[]}]}.
     */
    private void importVisualReferencePacks(JsonNode packs, Story story) {
        if (!packs.isArray()) {
            return;
        }
        for (JsonNode packNode : packs) {
            visualReferencePackRepository.save(StoryVisualReferencePack.builder()
                    .id(requireText(packNode, "id"))
                    .story(story)
                    .kind(VisualReferenceKind.valueOf(requireText(packNode, "kind").toUpperCase()))
                    .label(requireText(packNode, "label"))
                    .immutableFacts(toStringList(packNode.path("immutableFacts")))
                    .build());
        }
    }

    /**
     * StoryPersona(§2.3) - personas.<CAST_TAG>는 cast.speakers.<CAST_TAG>와 1:1(프론트 검증기가
     * 이미 강제하지만, speakerId/samePersonKey는 여기서도 그대로 복사해 조인 없이 바로 조회/검증
     * 가능하게 한다). story_id+cast_tag가 유니크 키라 cast와 마찬가지로 재삽입 전에 flush한다.
     */
    private void importPersonas(JsonNode personas, JsonNode cast, Story story) {
        JsonNode personasNode = personas.path("personas");
        if (!personasNode.isObject()) {
            return;
        }
        personaRepository.deleteAll(personaRepository.findByStory_Id(story.getId()));
        personaRepository.flush();
        var speakers = cast.path("speakers");
        var fieldNames = personasNode.fieldNames();
        while (fieldNames.hasNext()) {
            String castTag = fieldNames.next();
            JsonNode personaNode = personasNode.path(castTag);
            JsonNode speakerNode = speakers.path(castTag);
            personaRepository.save(StoryPersona.builder()
                    .story(story)
                    .castTag(castTag)
                    .speakerId(requireText(personaNode, "speakerId"))
                    .role(requireText(personaNode, "role"))
                    .ageBand(requireText(personaNode, "ageBand"))
                    .personalityTraits(toStringList(personaNode.path("personality").path("traits")))
                    .personalityOneLiner(requireText(personaNode.path("personality"), "oneLiner"))
                    .speechEndings(toStringList(personaNode.path("speechStyle").path("endings")))
                    .speechCatchphrases(toStringList(personaNode.path("speechStyle").path("catchphrases")))
                    .sentenceLengthBias(requireText(personaNode.path("speechStyle"), "sentenceLengthBias"))
                    .emotionRangeAllowed(toStringList(personaNode.path("emotionRange").path("allowed")))
                    .emotionCapNote(requireText(personaNode.path("emotionRange"), "capNote"))
                    .voiceTexture(toStringList(personaNode.path("voiceTexture")))
                    .appearanceFacts(toStringList(personaNode.path("appearanceFacts")))
                    .relationships(toPersonaRelationships(personaNode.path("relationships")))
                    .knowledgeKnows(toStringList(personaNode.path("knowledgeBoundary").path("knows")))
                    .knowledgeDoesNotKnow(toStringList(personaNode.path("knowledgeBoundary").path("doesNotKnow")))
                    .knowledgeNeverRevealsFirst(toStringList(personaNode.path("knowledgeBoundary").path("neverRevealsFirst")))
                    .samePersonKey(optionalText(speakerNode, "samePersonKey"))
                    .build());
        }
    }

    private List<PersonaRelationship> toPersonaRelationships(JsonNode arrayNode) {
        if (!arrayNode.isArray()) {
            return List.of();
        }
        return objectMapper.convertValue(arrayNode, new TypeReference<List<PersonaRelationship>>() {});
    }

    private String joinLines(JsonNode arrayNode) {
        if (!arrayNode.isArray() || arrayNode.isEmpty()) {
            throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "요청 형식이 올바르지 않아요.");
        }
        return String.join(" ", toStringList(arrayNode));
    }

    private List<String> toStringList(JsonNode arrayNode) {
        List<String> values = new ArrayList<>();
        for (JsonNode value : arrayNode) {
            values.add(value.asText());
        }
        return values;
    }

    private List<ChoiceCopyVariant> toChoiceCopyVariants(JsonNode arrayNode) {
        if (!arrayNode.isArray()) {
            return List.of();
        }
        return objectMapper.convertValue(arrayNode, new TypeReference<List<ChoiceCopyVariant>>() {});
    }

    private record SegmentToSave(int order, String kind, boolean isBranchPoint, Map<String, Object> payload) {}

    /** scene.segments[]와 fallback.segments[] 양쪽에서 공유하는 세그먼트 단위 루프 - 형태는 동일하고 소유자만 다르다. */
    /** 이 페이로드가 정의하는 anchor segment id 전부 - fallback의 rejoin.target이 가리킬 수 있는 곳. */
    static Set<String> anchorSegmentIds(JsonNode generatedContent) {
        Set<String> ids = new java.util.LinkedHashSet<>();
        for (JsonNode sceneNode : generatedContent.path("scenes")) {
            for (JsonNode segmentNode : sceneNode.path("segments")) {
                if ("anchor".equals(segmentNode.path("kind").asText("")) && segmentNode.path("id").isTextual()) {
                    ids.add(segmentNode.path("id").asText());
                }
            }
        }
        return ids;
    }

    private int importSegments(JsonNode segmentsNode, Consumer<SegmentToSave> save) {
        int order = 0;
        int count = 0;
        for (JsonNode segmentNode : segmentsNode) {
            String kind = requireText(segmentNode, "kind");
            save.accept(new SegmentToSave(order++, kind, "interaction".equals(kind), payloadWithoutKind(segmentNode)));
            count++;
        }
        return count;
    }

    private Map<String, Object> payloadWithoutKind(JsonNode segmentNode) {
        Map<String, Object> map = objectMapper.convertValue(segmentNode, new TypeReference<LinkedHashMap<String, Object>>() {});
        map.remove("kind");
        return map;
    }

    private Map<String, Object> toMap(JsonNode node) {
        return JacksonConversion.toMap(objectMapper, node);
    }

    /** 필드가 없거나 null이면 null. */
    private String optionalText(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() ? null : value.asText(null);
    }

    private JsonNode requireObject(JsonNode body, String field) {
        JsonNode value = body == null ? null : body.get(field);
        if (value == null || !value.isObject()) {
            throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "요청 형식이 올바르지 않아요.");
        }
        return value;
    }

    private String requireText(JsonNode node, String field) {
        String value = node.path(field).asText("").trim();
        if (value.isEmpty()) {
            throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "요청 형식이 올바르지 않아요.");
        }
        return value;
    }
}
