package com.qstory.backend.companionchat.service;

import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.story.Anchor;
import com.qstory.backend.story.ChildFacingTerms;
import com.qstory.backend.companionchat.CompanionInteractionMode;
import com.qstory.backend.realtimeimage.RealtimeImageKind;
import com.qstory.backend.realtimeimage.entity.RealtimeImage;
import com.qstory.backend.realtimeimage.service.RealtimeImagePrompts;
import com.qstory.backend.livebranch.service.LiveBranchGenerationService;
import com.qstory.backend.realtimeimage.service.RealtimeImageService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import com.qstory.backend.common.error.AbortException;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.error.ProviderErrorCode;
import com.qstory.backend.common.error.ProviderException;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.companionchat.entity.CompanionChatTurn;
import com.qstory.backend.companionchat.repository.CompanionChatTurnRepository;
import com.qstory.backend.conversationrecord.ConversationAttribution;
import com.qstory.backend.conversationrecord.service.ConversationRecordService;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.config.DialogueProperties;
import com.qstory.backend.provider.ProviderReadiness;
import com.qstory.backend.provider.audio.NormalizedAudio;
import com.qstory.backend.provider.audio.service.AudioNormalizer;
import com.qstory.backend.provider.gemini.util.GeminiTtsClient;
import com.qstory.backend.provider.openrouter.SynthesizedAudio;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.provider.rtzr.RtzrTranscriptionResult;
import com.qstory.backend.provider.rtzr.util.RtzrSttClient;
import com.qstory.backend.provider.audio.AudioPayload;
import com.qstory.backend.story.service.StoryRegistryService.ResolvedCompanionContext;
import com.qstory.backend.voicecast.service.VoiceCastService;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * LLM 호출 한 번, TTS 호출 한 번. 앵커와 무관하며 anchors/families/options는 절대 반환하지 않고 응답과 그
 * 오디오만 반환한다. LLM 라우팅은 여전히 OpenRouter, TTS는 GeminiTtsClient(직접 호출)로 나뉜다.
 */
@Service
public class CompanionChatPipelineService {

    private static final Logger log = LoggerFactory.getLogger(CompanionChatPipelineService.class);

    private final AppProperties config;
    private final AudioNormalizer normalizer;
    private final RtzrSttClient sttClient;
    private final OpenRouterClient openRouterClient;
    private final GeminiTtsClient geminiTtsClient;
    private final VoiceCastService voiceCastService;
    private final CompanionChatTurnRepository turnRepository;
    private final ConversationRecordService conversationRecordService;
    private final DialogueProperties dialogueProperties;
    /** 시도 장면 막힘 그림을 실시간으로 만드는 서비스 - 없으면(테스트) 미리 만든 그림만 쓴다. */
    private final RealtimeImageService realtimeImageService;
    /** 질문 초대에서 아이의 새 계획을 선택지로 만들 수 있는지(켜짐·상한) 묻는 데만 쓴다 - 생성 자체는 프런트가 수락 뒤 요청한다. */
    private final LiveBranchGenerationService liveBranchGenerationService;

    public CompanionChatPipelineService(
            AppProperties config, AudioNormalizer normalizer, RtzrSttClient sttClient,
            OpenRouterClient openRouterClient, GeminiTtsClient geminiTtsClient, VoiceCastService voiceCastService,
            CompanionChatTurnRepository turnRepository, ConversationRecordService conversationRecordService,
            DialogueProperties dialogueProperties, RealtimeImageService realtimeImageService,
            @org.springframework.lang.Nullable LiveBranchGenerationService liveBranchGenerationService) {
        this.dialogueProperties = dialogueProperties == null ? new DialogueProperties(null) : dialogueProperties;
        this.realtimeImageService = realtimeImageService;
        this.liveBranchGenerationService = liveBranchGenerationService;
        this.config = config;
        this.normalizer = normalizer;
        this.sttClient = sttClient;
        this.openRouterClient = openRouterClient;
        this.geminiTtsClient = geminiTtsClient;
        this.voiceCastService = voiceCastService;
        this.turnRepository = turnRepository;
        this.conversationRecordService = conversationRecordService;
    }

    /**
     * 정규화 → STT → 빈 transcript 체크의 3단계. 컴패니언 챗에는 분기/패밀리 개념이 없기 때문에
     * (클래스 상단 주석 참고) 실패 시에도 이 클래스의 단순 failureEnvelope만 반환한다.
     */
    public Map<String, Object> transcribe(
            ResolvedCompanionContext context, String sourceMimeType, byte[] audio, RequestDeadline deadline,
            ConversationAttribution attribution) {
        if (!com.qstory.backend.extension.learning.WhisperAddon.ready(ProviderReadiness.of(config).stt())) {
            return failureEnvelope(
                    ProviderErrorCode.STT_PROVIDER_NOT_CONFIGURED, "stt", false,
                    "실제 음성 인식 공급자가 아직 연결되지 않았어요.");
        }
        try {
            NormalizedAudio normalized = normalizer.normalize(audio, sourceMimeType, deadline);
            RtzrTranscriptionResult speech = com.qstory.backend.extension.learning.WhisperAddon.transcribe(
                    sttClient, normalized, context.sttKeywords(), deadline);
            if (speech.transcript() == null || speech.transcript().isEmpty()) {
                return failureEnvelope(
                        ProviderErrorCode.NO_SPEECH_DETECTED, "stt", true,
                        "이번에는 말소리를 문장으로 확인하지 못했어요.");
            }
            conversationRecordService.recordCompanionTranscript(
                    context.story().storyId(), context.sceneId(), speech.transcript(), speech.locale(),
                    normalized.mimeType(), attribution);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("ok", true);
            result.put("transcript", speech.transcript());
            return result;
        } catch (AbortException abort) {
            return failureEnvelope(
                    ProviderErrorCode.SPEECH_PIPELINE_TIMEOUT, "stt", true,
                    "목소리를 인식하는 시간이 길어졌어요. 잠시 후 다시 말해 주세요.");
        } catch (ApiException apiError) {
            // STT 업체 장애(STT_UNAVAILABLE)만 200 실패 봉투가 아니라 503으로 그대로 올린다.
            if (apiError.code() == ErrorCode.STT_UNAVAILABLE) {
                throw apiError;
            }
            return failureEnvelope(
                    ProviderErrorCode.SPEECH_PIPELINE_FAILED, "stt", true, "지금은 목소리를 인식하지 못했어요.");
        } catch (ProviderException providerException) {
            return failureEnvelope(
                    providerException.code(), providerException.stage(), providerException.retryable(),
                    providerException.safeDetail());
        } catch (Exception other) {
            return failureEnvelope(
                    ProviderErrorCode.SPEECH_PIPELINE_FAILED, "stt", true, "지금은 목소리를 인식하지 못했어요.");
        }
    }

    public Map<String, Object> respond(
            ResolvedCompanionContext context, UUID conversationId, String transcript, RequestDeadline deadline,
            ConversationAttribution attribution) {
        return respond(context, conversationId, transcript, DialogueInput.empty(), null, false, deadline, attribution);
    }

    /**
     * @param dialogue     대화 기록·장면·실행한 행동·정리 신호(Q-31)
     * @param inviteAnchor 질문 초대 중이면 그 앵커(행동 제안을 고를 범위), 상시 대화면 null
     * @param deferAudio   true면 음성을 만들지 않고 글 답만 바로 돌려준다 - 클라이언트가 말풍선을 먼저 띄우고
     *                     같은 목소리 설정의 POST /v1/narrations/stream으로 음성을 따로 받는다. 답 음성(TTS)이
     *                     대화 한 턴 기다림의 대부분이라서다(PM 피드백 - 로딩이 길다).
     */
    public Map<String, Object> respond(
            ResolvedCompanionContext context, UUID conversationId, String transcript, DialogueInput dialogue,
            Anchor inviteAnchor, boolean deferAudio, RequestDeadline deadline, ConversationAttribution attribution) {
        return respond(context, conversationId, transcript, dialogue, inviteAnchor, deferAudio, deadline, attribution, null);
    }

    /**
     * @param onResponseText null이 아니면 답을 스트리밍으로 받아, 정리·검사를 마친 답 문장이 나오는 즉시 한 번 넘긴다
     *                       (태그·replyKind 등 나머지는 반환값에). 컨트롤러가 이 문장을 먼저 내려보내 말풍선과 음성
     *                       요청이 답 전체를 기다리지 않게 한다. 반환값은 null일 때와 같다.
     */
    public Map<String, Object> respond(
            ResolvedCompanionContext context, UUID conversationId, String transcript, DialogueInput dialogue,
            Anchor inviteAnchor, boolean deferAudio, RequestDeadline deadline, ConversationAttribution attribution,
            Consumer<String> onResponseText) {
        ProviderReadiness readiness = ProviderReadiness.of(config);
        if (!readiness.llm() || !readiness.tts()) {
            return failureEnvelope(
                    ProviderErrorCode.RESPONSE_PROVIDER_NOT_CONFIGURED, "response", false,
                    "대화 공급자가 아직 연결되지 않았어요.");
        }
        // 스트리밍으로 답 문장이 이미 나갔는지 - 나간 뒤 실패하면 프런트가 그 문장으로 마무리하므로 대체 답을 또 보내지 않는다.
        boolean[] textSent = {false};
        Consumer<String> trackedOnResponseText = onResponseText == null ? null : text -> {
            textSent[0] = true;
            onResponseText.accept(text);
        };
        try {
            return respondToTranscript(
                    context, conversationId, transcript, dialogue, inviteAnchor, deferAudio, deadline, attribution,
                    trackedOnResponseText);
        } catch (Exception error) {
            Map<String, Object> failure = failedResult(error);
            // 도움(힌트) 요청은 프런트가 미리 녹음한 도움 대사로 돌아가므로 실패를 그대로 알린다.
            if (textSent[0] || dialogue.isHelp() || dialogue.isActivity()) {
                return failure;
            }
            return fallbackReply(context, deferAudio, failure, error);
        }
    }

    /**
     * LLM이 답을 못 만들었을 때(공급자 장애·키 거절·잔액 부족·시간 초과) 그레텔이 하는 준비된 한 줄. 대화를 오류 화면으로
     * 끊지 않고 아이 차례로 돌려서 다시 말하게 한다. 답을 꾸며 내지 않고 되묻기만 한다.
     */
    static final String FALLBACK_REPLY_TEXT = "음, 잠깐 생각이 안 났어. 한 번만 더 말해 줄래?";

    /**
     * 준비된 한 줄을 평범한 답(ANSWER) 모양으로 돌려준다 - 프런트는 보통 답처럼 말풍선을 띄우고 같은 목소리 설정으로 음성을
     * 받는다(deferAudio). 음성(TTS)은 LLM과 다른 공급자라 LLM 장애에도 보통 살아 있다. 어떤 실패였는지는 fallback에 같이
     * 내려 보내 운영 지표에 남기고(프런트 dialogue_step REPLY fallback_code), 여기서도 경고 로그를 남긴다
     * (Grafana: |= "companion-chat.fallback-reply"). 대화 원장·태그 행은 남기지 않는다(LLM 답이 아니다).
     */
    private Map<String, Object> fallbackReply(
            ResolvedCompanionContext context, boolean deferAudio, Map<String, Object> failure, Exception error) {
        @SuppressWarnings("unchecked")
        Map<String, Object> detail = (Map<String, Object>) failure.get("failure");
        log.warn("companion-chat.fallback-reply storyId={} sceneId={} code={} stage={} cause={}",
                context.story().storyId(), context.sceneId(), detail.get("code"), detail.get("stage"), error.toString());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("responseText", FALLBACK_REPLY_TEXT);
        result.put("safety", Map.of("mode", CompanionInteractionMode.ANSWER.name()));
        Map<String, Object> dialogueResult = new LinkedHashMap<>();
        dialogueResult.put("replyKind", "ANSWER");
        dialogueResult.put("childWantsToEnd", false);
        dialogueResult.put("childMeaning", "");
        dialogueResult.put("asksForHelp", false);
        dialogueResult.put("proposedActionFamilyId", null);
        result.put("dialogue", dialogueResult);
        result.put("speakerId", context.primarySpeakerId());
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("code", detail.get("code"));
        fallback.put("stage", detail.get("stage"));
        result.put("fallback", fallback);
        // 예전 클라이언트(deferAudio 없음)에는 음성 없이 글만 간다 - 프런트가 글만 보여 준다.
        if (deferAudio) {
            result.put("audioDeferred", true);
        }
        return result;
    }

    private Map<String, Object> respondToTranscript(
            ResolvedCompanionContext context, UUID conversationId, String transcript, DialogueInput dialogue,
            Anchor inviteAnchor, boolean deferAudio, RequestDeadline deadline, ConversationAttribution attribution,
            Consumer<String> onResponseText) {
        long startedAt = System.nanoTime();
        ChildFacingTerms terms = ChildFacingTerms.forScene(
                context.story().storyId(), context.sceneId(),
                dialogue.scene() == null ? List.of() : dialogue.scene().recentLines());
        OpenRouterClient.CompanionRequest request = new OpenRouterClient.CompanionRequest(
                transcript, context.versions().promptVersion(), context.story().title(), context.primarySpeakerId(),
                context.allowedSpeakerIds(), context.forbiddenKnowledge(), context.persona(), dialogue, inviteAnchor,
                terms, attemptPolicy(context), liveBranchAvailable(context, inviteAnchor),
                dialogue.preReading() ? context.story().coverImageUrl() : null,
                dialogue.isActivity() ? List.of()
                        : com.qstory.backend.story.StoryKnowledgeBoundary.hiddenAt(context.story(), context.sceneId()));
        OpenRouterClient.CompanionReply reply = onResponseText == null
                ? openRouterClient.generateCompanionReply(request, deadline)
                : openRouterClient.streamCompanionReply(request, deadline, onResponseText);
        long llmMs = (System.nanoTime() - startedAt) / 1_000_000;

        turnRepository.save(CompanionChatTurn.builder()
                .id(UUID.randomUUID())
                .conversationId(conversationId)
                .storyId(context.story().storyId())
                .sceneId(context.sceneId())
                .occurredAt(Instant.now())
                .interactionMode(CompanionInteractionMode.valueOf(reply.interactionMode()))
                .topicTag(reply.topicTag())
                .toneTag(reply.toneTag())
                .valueTag(reply.valueTag())
                .build());
        // 태그만 남기는 위 행과 별개로, 아이의 말과 캐릭터의 답 원문을 대화 원장에 남긴다(db/schema/052).
        // 그레텔 대화 지시는 라우팅 프롬프트와 따로 바뀌므로 두 버전을 함께 남긴다(예: QSTORY_ROUTE_PROMPT_V7_COVERAGE+GRETEL_DIALOGUE_V4).
        // 실패해 보기(TRY_FAIL) 답은 route가 TRY_AND_FAIL로 남는다(ConversationRecordService).
        conversationRecordService.recordCompanionTurn(
                context.story().storyId(), context.sceneId(), conversationId, transcript, reply,
                context.versions().promptVersion() + "+"
                        + (dialogue.preReading() ? OpenRouterClient.PRE_READING_PROMPT_VERSION
                            : dialogue.workshop() != null ? OpenRouterClient.WORKSHOP_PROMPT_VERSION
                            : dialogue.robot() != null ? OpenRouterClient.ROBOT_PROMPT_VERSION
                            : OpenRouterClient.companionPromptVersion(dialogueProperties.tryAndFail()))
                        + (!dialogue.isActivity() && com.qstory.backend.extension.learning.ExtensionFlags.storyPal()
                                ? "+" + com.qstory.backend.extension.learning.StoryPalAddon.VERSION : ""),
                attribution, request.attemptActive() ? dialogue.attempt().active().turn() : null);

        SynthesizedAudio generatedAudio = null;
        String ttsFailureCode = null;
        long ttsStartedAt = System.nanoTime();
        if (!deferAudio) {
            try {
                var cast = voiceCastService.voiceCastForSpeaker(context.story().storyId(), reply.speakerId());
                var ttsInput = voiceCastService.buildGeminiTtsPerformanceInput(
                        context.story().storyId(), reply.speakerId(), reply.responseText());
                generatedAudio = geminiTtsClient.synthesize(ttsInput, cast.voice(), 1.0, deadline);
            } catch (ProviderException error) {
                ttsFailureCode = error.code().name();
            } catch (AbortException abort) {
                ttsFailureCode = "SPEECH_PIPELINE_TTS_TIMEOUT";
            } catch (Exception other) {
                ttsFailureCode = "SPEECH_PIPELINE_TTS_FAILED";
            }
        }
        // 대화 한 턴이 어디서 오래 걸리는지 나눠 본다(Grafana: |= "companion-chat.timing").
        log.info("companion-chat.timing llm_ms={} tts_ms={} deferred_audio={} help={} streamed={}",
                llmMs, deferAudio ? 0 : (System.nanoTime() - ttsStartedAt) / 1_000_000, deferAudio, dialogue.isHelp(),
                onResponseText != null);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("responseText", reply.responseText());
        if (dialogue.isActivity()) result.put("activity", dialogue.activity());
        result.put("safety", Map.of("mode", reply.interactionMode()));
        // Q-31 대화 표시 - 클라이언트가 종료·도움·행동 확인 단계를 정하는 데 쓴다.
        Map<String, Object> dialogueResult = new LinkedHashMap<>();
        dialogueResult.put("replyKind", reply.replyKind());
        dialogueResult.put("childWantsToEnd", reply.childWantsToEnd());
        dialogueResult.put("childMeaning", reply.childMeaning());
        dialogueResult.put("asksForHelp", reply.asksForHelp());
        dialogueResult.put("proposedActionFamilyId", reply.proposedActionFamilyId());
        // 받아 적은 아이 말을 다듬은 글 - 화면 말풍선만 바꾼다. 원장과 분기에는 받아 적은 글 그대로 남긴다.
        if (reply.childTextCorrected() != null && !reply.childTextCorrected().equals(transcript)) {
            dialogueResult.put("childTextCorrected", reply.childTextCorrected());
        }
        // 새 선택지 제안(NEW_BRANCH) - 아이가 수락하면 프런트가 이 말로 POST /v1/live-branch를 불러 분기를 만든다.
        if (OpenRouterClient.NEW_BRANCH.equals(reply.replyKind())) {
            Map<String, Object> newBranch = new LinkedHashMap<>();
            newBranch.put("transcript", transcript);
            newBranch.put("meaning", reply.childMeaning());
            dialogueResult.put("newBranch", newBranch);
        }
        // 시도 장면을 시작했으면 장면 줄(내레이터·인물 목소리로 먼저 들려줄 것)과 장면 안 대화 횟수 상한을 함께 내려 준다.
        if (OpenRouterClient.TRY_FAIL.equals(reply.replyKind())) {
            Map<String, Object> attempt = new LinkedHashMap<>();
            attempt.put("scene", reply.attemptScene().stream()
                    .map(line -> Map.of("speakerId", line.speakerId(), "text", line.text()))
                    .toList());
            attempt.put("maxTurns", dialogueProperties.maxAttemptTurns());
            // 막힌 줄(3번째 줄)에서 배경으로 보여 줄 그림 - 요청의 후보 중 하나, 맞는 그림이 없으면 null(앱은 지금 그림으로 연출한다).
            attempt.put("backdropAssetId", reply.attemptBackdropId());
            // 아이가 말한 그대로의 막힌 그림을 실시간(Higgsfield)으로 만들기 시작한다 - 20~50초 걸리므로 프런트가 id로 지켜보다
            // 완성되면 위 그림 대신 바꿔 보여 준다. 상한에 닿았거나 꺼져 있으면 null.
            UUID imageJobId = startAttemptImage(context, inviteAnchor, dialogue, reply, attribution, conversationId);
            attempt.put("imageJobId", imageJobId == null ? null : imageJobId.toString());
            dialogueResult.put("attempt", attempt);
        }
        // 동화작가 - 아이가 이야기를 하나 더 지어 말했으면 그 장면을 그리기 시작한다(답과 같이 내려가고 그림은 뒤에서 그린다).
        if (authorTurnWanted(dialogue, reply)) {
            UUID turnImage = startAuthorTurnImage(context, dialogue, reply, transcript, attribution, conversationId);
            dialogueResult.put("imageJobId", turnImage == null ? null : turnImage.toString());
        }
        result.put("dialogue", dialogueResult);
        // QStory Extension Kit: learning metadata cannot change story routing.
        if (!dialogue.isActivity() && com.qstory.backend.extension.learning.ExtensionFlags.storyPal()) {
            boolean protectedTurn = "GENTLE_REDIRECT".equals(reply.interactionMode())
                    || List.of("TRY_FAIL", "ATTEMPT_END", "NEW_BRANCH", "CLOSE", "REDIRECT").contains(reply.replyKind())
                    || reply.proposedActionFamilyId() != null || request.attemptActive();
            var nextLearning = com.qstory.backend.extension.learning.LearningReducer.next(
                    dialogue.learning(), reply.learningFeedback(), protectedTurn);
            result.put("learning", com.qstory.backend.extension.learning.StoryPalAddon.stateMap(nextLearning));
            result.put("learningPolicyVersion", com.qstory.backend.extension.learning.StoryPalAddon.VERSION);
        }
        if (generatedAudio != null) {
            result.put("audio", AudioPayload.of(generatedAudio.mimeType(), generatedAudio.audio()));
        }
        if (ttsFailureCode != null) {
            result.put("ttsFailureCode", ttsFailureCode);
        }
        if (deferAudio) {
            result.put("audioDeferred", true);
            // 음성을 미뤘으면 서버가 읽었을 목소리를 같이 알려 준다. 독후활동 화면은 이 목소리로 음성을 따로 받는다
            // (기자는 인터뷰 상대, 나머지는 내레이터). 예전엔 화면이 목소리를 몰라 미루지 못해 한 턴이 10초씩 걸렸다(12-02 p95 알림).
            result.put("speakerId", reply.speakerId());
        }
        return result;
    }

    /**
     * 시도 장면 막힘 그림을 실시간으로 만들기 시작한다(질문 지점·세션당 상한 안이면). 생성은 realtimeImageExecutor에서 돌고, 프런트가
     * GET /v1/realtime-images/{id}로 받아 막힌 줄의 배경을 바꾼다. 어떤 이유로든 못 만들면 null - 미리 만든 그림 그대로 간다.
     */
    private UUID startAttemptImage(
            ResolvedCompanionContext context, Anchor inviteAnchor, DialogueInput dialogue,
            OpenRouterClient.CompanionReply reply, ConversationAttribution attribution, UUID conversationId) {
        if (realtimeImageService == null || !realtimeImageService.enabled() || inviteAnchor == null
                || reply.attemptScene().isEmpty()) {
            return null;
        }
        try {
            UUID sessionId = attribution != null && attribution.sessionId() != null ? attribution.sessionId() : conversationId;
            String storyId = context.story().storyId();
            String anchorId = storyId + "-Q-" + inviteAnchor.slot();
            RealtimeImage reservation = realtimeImageService.reserve(sessionId, storyId, anchorId, RealtimeImageKind.ATTEMPT);
            if (reservation == null) {
                return null;
            }
            List<String> sceneLines = reply.attemptScene().stream().map(OpenRouterClient.SceneLine::text).toList();
            List<String> labels = attemptCharacters(inviteAnchor, reply);
            String blocked = dialogue.attempt() == null ? null : dialogue.attempt().backdrops().stream()
                    .filter(backdrop -> backdrop.id().equals(reply.attemptBackdropId()))
                    .map(DialogueInput.Backdrop::shows)
                    .findFirst().orElse(null);
            // 지금 장면의 그림·줄거리를 연속성 정보로 넘긴다 - 없으면 헨젤이 쇠창살 밖에 서 있는 식으로 설정이 어긋난다(10/21 확인).
            String background = null;
            if (dialogue.scene() != null) {
                List<String> parts = new ArrayList<>();
                if (dialogue.scene().visual() != null && !dialogue.scene().visual().isBlank()) {
                    parts.add("The current picture shows (Korean): " + dialogue.scene().visual() + ".");
                }
                List<String> soFar = dialogue.scene().storySoFar();
                if (soFar != null && !soFar.isEmpty()) {
                    parts.add("Story so far (Korean): " + String.join(" ", soFar.subList(Math.max(0, soFar.size() - 2), soFar.size())) + ".");
                }
                parts.add("Keep every character where the story has put them (for example a character locked in a cage stays inside it).");
                background = String.join(" ", parts);
            }
            String prompt = RealtimeImagePrompts.attemptPrompt(
                    inviteAnchor.summary(), sceneLines, blocked, labels,
                    realtimeImageService.characterFacts(storyId, labels), background);
            realtimeImageService.generateAsync(reservation, prompt, realtimeImageService.referenceSheetUrls(storyId, labels));
            return reservation.getId();
        } catch (Exception error) {
            log.warn("realtime-image.attempt-start-failed storyId={} cause={}", context.story().storyId(), error.toString());
            return null;
        }
    }

    /** 그림으로 그릴 만한 답인지. 엉뚱한 말을 돌려세운 턴, 끝내자는 턴, 도와달라는 턴은 그리지 않는다. */
    static boolean authorTurnWanted(DialogueInput dialogue, OpenRouterClient.CompanionReply reply) {
        return dialogue.workshop() != null && "AUTHOR".equals(dialogue.workshop().activity())
                && !"GENTLE_REDIRECT".equals(reply.interactionMode())
                && !List.of("CLOSE", "REDIRECT").contains(reply.replyKind())
                && !reply.asksForHelp() && !reply.childWantsToEnd();
    }

    /**
     * 동화작가 답 그림. LLM을 더 부르지 않고 아이 말·뜻으로 프롬프트를 만들고, 고른 장면 원래 삽화와 앞 턴 그림을 참고 그림으로 붙인다.
     * 1k·low로 그려 1280px JPEG로 줄여 올린다(장당 약 $0.075). 세션당 authorTurnMax장을 넘으면 null.
     */
    private UUID startAuthorTurnImage(ResolvedCompanionContext context, DialogueInput dialogue,
            OpenRouterClient.CompanionReply reply, String transcript, ConversationAttribution attribution, UUID conversationId) {
        if (realtimeImageService == null || !realtimeImageService.enabled() || transcript == null || transcript.isBlank()) {
            return null;
        }
        try {
            UUID sessionId = attribution != null && attribution.sessionId() != null ? attribution.sessionId() : conversationId;
            String storyId = context.story().storyId();
            var previous = realtimeImageService.latestReady(sessionId, RealtimeImageService.AUTHOR_TURN_ANCHOR);
            RealtimeImage reservation = realtimeImageService.reserve(sessionId, storyId,
                    RealtimeImageService.AUTHOR_TURN_ANCHOR, RealtimeImageKind.ACTIVITY, realtimeImageService.authorTurnMax());
            if (reservation == null) {
                return null;
            }
            List<String> references = new ArrayList<>();
            String sceneArt = dialogue.workshop().sceneImageUrl();
            if (sceneArt != null && !sceneArt.isBlank()) references.add(sceneArt);
            previous.map(RealtimeImage::getImageUrl).filter(url -> url != null && !url.isBlank()).ifPresent(references::add);
            String prompt = RealtimeImagePrompts.authorTurnPrompt(context.story().title(), dialogue.workshop().topic(),
                    transcript, reply.childMeaning(), previous.isPresent(), authorTurnCast(context.story()));
            realtimeImageService.generateAsync(reservation, prompt, references, realtimeImageService.authorTurnOptions());
            return reservation.getId();
        } catch (Exception error) {
            log.warn("realtime-image.author-turn-start-failed storyId={} cause={}", context.story().storyId(), error.toString());
            return null;
        }
    }

    /** 동화작가 턴 그림에 알려 줄 책 인물 "이름: 생김새". 안내자(큐돌이)와 내레이터는 빼고, 생김새가 없으면 이름만 둔다. */
    static List<String> authorTurnCast(com.qstory.backend.story.StoryManifest story) {
        if (story == null || story.cast() == null) return List.of();
        return story.cast().values().stream()
                .filter(entry -> "character".equalsIgnoreCase(entry.role()))
                .filter(entry -> entry.displayName() != null && !entry.displayName().isBlank())
                .map(entry -> entry.profile() == null || entry.profile().isBlank()
                        ? entry.displayName().strip()
                        : entry.displayName().strip() + ": " + entry.profile().strip())
                .toList();
    }

    /** 시도 장면에 그릴 인물 - 남매는 늘 함께 있고, 장면 줄에 마녀·할머니·새가 나오면 더한다(내레이터는 인물이 아니다). */
    /** 이 질문 지점에서 새 선택지를 만들 수 있는지 - 실시간 분기 생성이 켜져 있고 앵커당 상한이 남았을 때. */
    private boolean liveBranchAvailable(ResolvedCompanionContext context, Anchor inviteAnchor) {
        if (inviteAnchor == null || !inviteAnchor.liveBranchGeneration() || liveBranchGenerationService == null) {
            return false;
        }
        String anchorId = context.story().anchors().entrySet().stream()
                .filter(entry -> entry.getValue() == inviteAnchor)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(null);
        return anchorId != null && liveBranchGenerationService.hasCapacity(anchorId);
    }

    public static List<String> attemptCharacters(Anchor inviteAnchor, OpenRouterClient.CompanionReply reply) {
        LinkedHashSet<String> labels = new LinkedHashSet<>(List.of("HANSEL", "GRETEL"));
        labels.addAll(RealtimeImageService.normalizeLabels(
                reply.attemptScene().stream().map(OpenRouterClient.SceneLine::speakerId).toList()));
        String text = reply.attemptScene().stream().map(OpenRouterClient.SceneLine::text).reduce("", String::concat)
                + (inviteAnchor.summary() == null ? "" : inviteAnchor.summary());
        if (text.contains("마녀")) labels.add("WITCH");
        else if (text.contains("할머니")) labels.add("OLD_WOMAN");
        if (text.contains("새")) labels.add("WHITE_BIRD");
        labels.remove("NARRATOR");
        return new ArrayList<>(labels);
    }

    /** 시도 장면 설정 - 스위치·상한(DialogueProperties)과 이 이야기 캐스트의 내레이터(장면 내레이션 목소리). */
    OpenRouterClient.AttemptPolicy attemptPolicy(ResolvedCompanionContext context) {
        if (!dialogueProperties.tryAndFail()) {
            return OpenRouterClient.AttemptPolicy.OFF;
        }
        String narrator = context.story().cast() == null ? null : context.story().cast().values().stream()
                .filter(cast -> cast != null && "NARRATOR".equalsIgnoreCase(cast.role()))
                .map(com.qstory.backend.story.CastEntry::speakerId)
                .findFirst()
                .orElse(null);
        return new OpenRouterClient.AttemptPolicy(
                true, dialogueProperties.maxAttemptsPerAnchor(), dialogueProperties.maxAttemptTurns(), narrator);
    }

    private Map<String, Object> failedResult(Exception error) {
        if (error instanceof AbortException) {
            return failureEnvelope(
                    ProviderErrorCode.SPEECH_PIPELINE_TIMEOUT, "response", true,
                    "답을 준비하는 시간이 길어졌어요. 잠시 후 다시 물어봐 주세요.");
        }
        if (error instanceof ProviderException providerException) {
            return failureEnvelope(
                    providerException.code(), providerException.stage(), providerException.retryable(),
                    providerException.safeDetail());
        }
        return failureEnvelope(
                ProviderErrorCode.SPEECH_PIPELINE_FAILED, "response", true, "지금은 대답을 준비하지 못했어요.");
    }

    private Map<String, Object> failureEnvelope(ProviderErrorCode code, String stage, boolean retryable, String safeDetail) {
        return failureEnvelope(code.name(), stage, retryable, safeDetail);
    }

    private Map<String, Object> failureEnvelope(String code, String stage, boolean retryable, String safeDetail) {
        Map<String, Object> failure = new LinkedHashMap<>();
        failure.put("code", code);
        failure.put("stage", stage);
        failure.put("retryable", retryable);
        failure.put("safeDetail", safeDetail);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", false);
        result.put("failure", failure);
        return result;
    }
}
