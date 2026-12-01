package com.qstory.backend.conversationrecord.service;

import com.qstory.backend.activity.ActivitySessionRecorder;
import com.qstory.backend.conversationrecord.ConversationInputMode;
import com.qstory.backend.conversationrecord.ConversationRecordKind;
import com.qstory.backend.common.util.ContactInfoMasker;
import com.qstory.backend.conversationrecord.ConversationAttribution;
import com.qstory.backend.conversationrecord.entity.ConversationRecord;
import com.qstory.backend.conversationrecord.repository.ConversationRecordRepository;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 대화 원장(conversation_record)에 쓰는 유일한 경로. 읽기는 활동 결과를 만들 때만 ActivityRecordReader가 한다. 아이 발화는 저장 전에
 * 연락처(전화번호·이메일·주민번호)만 가린다(ContactInfoMasker).
 *
 * <p>모든 메서드는 예외를 삼키고 로그만 남긴다 - 기록이 실패했다고 아이의 질문 응답이 실패해서는
 * 안 된다. 그래서 @Transactional 대신 TransactionTemplate을 try 안에서 쓴다: 어노테이션 방식은
 * insert가 커밋 시점(메서드 반환 후)에 실행되어 예외가 catch 밖으로 새어 나간다. REQUIRES_NEW라
 * 호출자의 트랜잭션(있다면)과도 분리된다.
 */
@Service
public class ConversationRecordService {

    private static final Logger log = LoggerFactory.getLogger(ConversationRecordService.class);

    /** 그레텔 대화에서 "실패해 보기" 장면을 들려준 턴의 route 값(상시대화 route는 보통 ANSWER/GENTLE_REDIRECT). */
    public static final String TRY_AND_FAIL_ROUTE = "TRY_AND_FAIL";

    private final ConversationRecordRepository repository;
    private final TransactionTemplate transaction;

    public ConversationRecordService(ConversationRecordRepository repository, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 활동 대화를 세션별로 짝지어 남기는 곳(db/schema/109). 없으면(단위 테스트) 원장에만 쓴다. */
    private ActivitySessionRecorder activitySessions;

    @Autowired(required = false)
    public void setActivitySessions(ActivitySessionRecorder activitySessions) {
        this.activitySessions = activitySessions;
    }

    /** 상시 대화 녹음의 STT 결과. */
    public void recordCompanionTranscript(
            String storyId, String sceneId, String transcript, String locale, String sourceMimeType,
            ConversationAttribution attribution) {
        save(base(ConversationRecordKind.COMPANION_TRANSCRIPT, storyId, sceneId, attribution.withInputMode(ConversationInputMode.VOICE))
                .locale(locale)
                .sourceMimeType(sourceMimeType)
                .childText(ContactInfoMasker.mask(transcript))
                .build());
    }

    /** 상시 대화 한 턴 - 아이의 말과 캐릭터의 답. */
    public void recordCompanionTurn(
            String storyId, String sceneId, UUID conversationId, String transcript,
            OpenRouterClient.CompanionReply reply, String promptVersion, ConversationAttribution attribution) {
        recordCompanionTurn(storyId, sceneId, conversationId, transcript, reply, promptVersion, attribution, null);
    }

    /**
     * @param attemptTurn 질문 초대의 시도 장면 안에서 한 말이면 장면 안 몇 번째 말인지, 아니면 null. 시도 장면 시작은
     *                    route TRY_AND_FAIL(장면 줄도 답 글에 함께 남긴다), 장면 안 대화는 TRY_AND_FAIL_TALK_n, 마침은
     *                    TRY_AND_FAIL_END_n(n = 장면 안 아이 말 수)으로 남긴다 - 무엇을 해 봤고 몇 번 이어졌는지 원장에서 보이게.
     */
    public void recordCompanionTurn(
            String storyId, String sceneId, UUID conversationId, String transcript,
            OpenRouterClient.CompanionReply reply, String promptVersion, ConversationAttribution attribution,
            Integer attemptTurn) {
        ConversationAttribution withSession = attribution.sessionId() != null
                ? attribution
                : new ConversationAttribution(
                        conversationId, attribution.childId(), attribution.tutorStudentId(), attribution.lessonId(),
                        attribution.inputMode(), attribution.userId(), attribution.userRole());
        String childText = ContactInfoMasker.mask(transcript);
        String route = companionRoute(reply, attemptTurn);
        String responseText = responseWithScene(reply);
        save(base(ConversationRecordKind.COMPANION_TURN, storyId, sceneId, withSession)
                .childText(childText)
                .responseText(responseText)
                .speakerId(reply.speakerId())
                .route(route)
                .topicTag(reply.topicTag())
                .toneTag(reply.toneTag())
                .valueTag(reply.valueTag())
                .promptVersion(promptVersion)
                // 설정한 기본 모델이 아니라 실제로 답한 모델 - 예비 모델이 답한 턴을 원장에서 가려 볼 수 있게(Q-67).
                .modelId(reply.modelId())
                .build());
        String activity = activityOf(sceneId);
        if (activitySessions != null && activity != null) {
            ConversationInputMode mode = withSession.inputMode() == null ? ConversationInputMode.TEXT : withSession.inputMode();
            activitySessions.answer(storyId, activity, childText, responseText, reply.speakerId(), route, mode.name(), withSession);
        }
    }

    /** 독서 후 활동에서 인물(speakerId)이나 큐돌이가 먼저 건넨 질문. 아이 말은 아직 없어 child_text는 빈 글이다. */
    public void recordActivityQuestion(
            String storyId, String activity, String speakerId, String question, String promptVersion,
            ConversationAttribution attribution) {
        save(base(ConversationRecordKind.ACTIVITY_QUESTION, storyId, activitySceneId(activity), attribution)
                .childText("")
                .responseText(question)
                .speakerId(speakerId)
                .promptVersion(promptVersion)
                .build());
        if (activitySessions != null) activitySessions.question(storyId, activity, speakerId, question, attribution);
    }

    /** 아이가 활동 결과에 넣기로 한 자기 생각(꼬마 기자단의 기자의 생각 한마디). */
    public void recordActivityThought(String storyId, String activity, String thought, ConversationAttribution attribution) {
        save(base(ConversationRecordKind.ACTIVITY_THOUGHT, storyId, activitySceneId(activity), attribution)
                .childText(ContactInfoMasker.mask(thought))
                .build());
        if (activitySessions != null) activitySessions.thought(storyId, activity, ContactInfoMasker.mask(thought), attribution);
    }

    /** 활동 대화는 scene_id 자리에 활동 이름을 쓴다(DialogueInput.activitySceneId). 독서 전만 이름이 다르다. */
    static String activitySceneId(String activity) {
        return "PRE_READING".equals(activity) ? "PRE-READING" : activity;
    }

    /** scene_id가 활동 자리면 그 활동, 이야기 장면이면 null. */
    static String activityOf(String sceneId) {
        if ("PRE-READING".equals(sceneId)) return "PRE_READING";
        return java.util.Set.of("REPORTER", "AUTHOR", "ROBOT").contains(sceneId) ? sceneId : null;
    }

    static String companionRoute(OpenRouterClient.CompanionReply reply, Integer attemptTurn) {
        if (OpenRouterClient.TRY_FAIL.equals(reply.replyKind())) {
            return TRY_AND_FAIL_ROUTE;
        }
        if (OpenRouterClient.ATTEMPT_END.equals(reply.replyKind())) {
            return TRY_AND_FAIL_ROUTE + "_END_" + (attemptTurn == null ? 0 : attemptTurn);
        }
        if (attemptTurn != null) {
            return TRY_AND_FAIL_ROUTE + "_TALK_" + attemptTurn;
        }
        return reply.interactionMode();
    }

    /** 시도 장면을 시작한 답은 장면 줄(화자: 글)을 앞에 붙여 남긴다 - 아이가 들은 장면 그대로. */
    static String responseWithScene(OpenRouterClient.CompanionReply reply) {
        if (reply.attemptScene().isEmpty()) {
            return reply.responseText();
        }
        StringBuilder text = new StringBuilder();
        for (OpenRouterClient.SceneLine line : reply.attemptScene()) {
            text.append('[').append(line.speakerId()).append("] ").append(line.text()).append(" / ");
        }
        return text.append(reply.responseText()).toString();
    }

    private static ConversationRecord.ConversationRecordBuilder base(
            ConversationRecordKind kind, String storyId, String sceneId, ConversationAttribution attribution) {
        return ConversationRecord.builder()
                .id(UUID.randomUUID())
                .recordedAt(Instant.now())
                .kind(kind)
                .sessionId(attribution.sessionId())
                .storyId(storyId)
                .sceneId(sceneId)
                .activity(activityOf(sceneId))
                .inputMode(attribution.inputMode() == null ? ConversationInputMode.TEXT : attribution.inputMode())
                .userId(attribution.userId())
                .userRole(attribution.userRole())
                .childId(attribution.childId())
                .tutorStudentId(attribution.tutorStudentId())
                .lessonId(attribution.lessonId());
    }

    private void save(ConversationRecord record) {
        try {
            transaction.executeWithoutResult(status -> repository.save(record));
        } catch (Exception error) {
            // 기록 실패는 아이 경험에 영향을 주지 않는다 - 그러나 조용히 묻히면 원장이 비는 것을
            // 아무도 모르므로 태그를 남긴다(Grafana: |= "conversation-record.failed").
            log.warn("conversation-record.failed kind={} storyId={} reason={}",
                    record.getKind(), record.getStoryId(), error.toString());
        }
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) return value;
        return value.substring(0, max);
    }
}
