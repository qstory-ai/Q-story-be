package com.qstory.backend.activity;

import com.qstory.backend.conversationrecord.ConversationAttribution;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 활동 대화를 세션 단위로 짝지어 남긴다(db/schema/109). ConversationRecordService가 원장에 쓸 때 함께 부른다.
 *
 * <p>짝짓는 규칙은 이렇다. 인물이나 큐돌이가 먼저 건넨 질문은 새 턴을 연다(아이 답은 아직 비어 있다). 아이가 말하면
 * 마지막 턴이 비어 있을 때 그 턴을 채우고, 아니면 직전에 들은 말(pending_prompt)을 질문으로 새 턴을 만든다.
 * 그래서 한 턴에는 아이가 들은 질문, 아이의 답, 돌아온 말이 함께 있다.
 *
 * <p>원장처럼 실패해도 아이 응답을 막지 않는다. 예외는 로그만 남긴다. 세션을 만든 사용자와 다른 사용자의 발화는
 * 그 세션에 붙이지 않는다(같은 sessionId를 다른 계정이 보내도 섞이지 않게).
 */
@Service
public class ActivitySessionRecorder {
    private static final Logger log = LoggerFactory.getLogger(ActivitySessionRecorder.class);
    static final Set<String> ACTIVITIES = Set.of("PRE_READING", "REPORTER", "AUTHOR", "ROBOT");

    private final ActivitySessionRepository sessions;
    private final ActivityTurnRepository turns;
    private final TransactionTemplate transaction;

    public ActivitySessionRecorder(ActivitySessionRepository sessions, ActivityTurnRepository turns,
            PlatformTransactionManager transactionManager) {
        this.sessions = sessions;
        this.turns = turns;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** 인물이나 큐돌이가 먼저 건넨 질문. */
    public void question(String storyId, String activity, String speakerId, String question, ConversationAttribution who) {
        run("question", activity, who, () -> {
            ActivitySession session = open(storyId, activity, who);
            if (session == null) return;
            ActivityTurn turn = newTurn(session.getId());
            turn.setQuestionText(question);
            turn.setQuestionSpeakerId(speakerId);
            turn.setAskedAt(Instant.now());
            turns.save(turn);
            session.setPendingPrompt(question);
            sessions.save(session);
        });
    }

    /** 아이의 말과 돌아온 말. */
    public void answer(String storyId, String activity, String childText, String replyText, String replySpeakerId,
            String route, String inputMode, ConversationAttribution who) {
        run("answer", activity, who, () -> {
            ActivitySession session = open(storyId, activity, who);
            if (session == null) return;
            ActivityTurn last = turns.findTopBySessionIdOrderBySeqDesc(session.getId()).orElse(null);
            ActivityTurn turn;
            if (last != null && last.getChildText() == null) {
                turn = last;
            } else {
                turn = newTurn(session.getId(), last == null ? 1 : last.getSeq() + 1);
                turn.setQuestionText(session.getPendingPrompt());
            }
            turn.setChildText(childText);
            turn.setReplyText(replyText);
            turn.setReplySpeakerId(replySpeakerId);
            turn.setRoute(route);
            turn.setInputMode(inputMode);
            turn.setRedirected("GENTLE_REDIRECT".equals(route));
            turn.setAnsweredAt(Instant.now());
            turns.save(turn);
            session.setPendingPrompt(replyText);
            sessions.save(session);
        });
    }

    /** 아이가 결과에 넣기로 한 생각. 마지막 값으로 덮는다. */
    public void thought(String storyId, String activity, String thought, ConversationAttribution who) {
        run("thought", activity, who, () -> {
            ActivitySession session = open(storyId, activity, who);
            if (session == null) return;
            session.setThought(thought);
            sessions.save(session);
        });
    }

    /** 세션이 없으면 만들고, 있으면 같은 사용자 · 같은 활동인지 확인한다. 다르면 null. */
    private ActivitySession open(String storyId, String activity, ConversationAttribution who) {
        sessions.insertIfAbsent(who.sessionId(), storyId, activity, who.userId(), who.userRole(), who.childId(),
                who.tutorStudentId(), who.lessonId(), Instant.now());
        ActivitySession session = sessions.findByIdForUpdate(who.sessionId()).orElse(null);
        if (session == null) return null;
        if (!Objects.equals(session.getUserId(), who.userId()) || !session.getActivity().equals(activity) || !session.getStoryId().equals(storyId)) {
            log.warn("activity-session.mismatch activity={} reason=owner-or-activity", activity);
            return null;
        }
        if ("NOT_STARTED".equals(session.getStatus())) session.setStatus(ActivitySession.IN_PROGRESS);
        return session;
    }

    private ActivityTurn newTurn(UUID sessionId) {
        int next = turns.findTopBySessionIdOrderBySeqDesc(sessionId).map(turn -> turn.getSeq() + 1).orElse(1);
        return newTurn(sessionId, next);
    }

    private static ActivityTurn newTurn(UUID sessionId, int seq) {
        ActivityTurn turn = new ActivityTurn();
        turn.setId(UUID.randomUUID());
        turn.setSessionId(sessionId);
        turn.setSeq(seq);
        return turn;
    }

    private void run(String step, String activity, ConversationAttribution who, Runnable work) {
        if (who == null || who.sessionId() == null || activity == null || !ACTIVITIES.contains(activity)) return;
        try {
            transaction.executeWithoutResult(status -> work.run());
        } catch (Exception error) {
            log.warn("activity-session.record-failed step={} activity={} reason={}", step, activity, error.toString());
        }
    }
}
