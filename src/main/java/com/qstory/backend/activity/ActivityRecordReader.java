package com.qstory.backend.activity;

import com.qstory.backend.conversationrecord.ConversationRecordKind;
import com.qstory.backend.conversationrecord.entity.ConversationRecord;
import com.qstory.backend.conversationrecord.repository.ConversationRecordRepository;
import com.qstory.backend.identity.security.CurrentUser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 활동 결과를 만들 때 그 세션의 대화를 대화 원장(conversation_record)에서 읽는다. 화면이 보낸 메모 대신 서버에 남은
 * 실제 질문과 답으로 결과를 만들기 위해서다. 같은 세션이면서 같은 사용자(익명이면 익명 행)가 남긴 행만 읽는다.
 */
@Component
public class ActivityRecordReader {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.qstory.backend.trial.TrialActivityAccess trialAccess;
    private final ConversationRecordRepository records;

    public ActivityRecordReader(ConversationRecordRepository records) { this.records = records; }

    /** 아이가 묻고 인물이 답한 한 턴. 인물이 엉뚱한 말을 부드럽게 돌린 턴(GENTLE_REDIRECT)은 answered가 false다. */
    public record Turn(String question, String answer, boolean answered) {}

    /** 인물이 먼저 건넨 질문들, 아이와 인물의 턴, 아이가 결과에 넣기로 한 마지막 생각. */
    public record Session(List<String> openers, List<Turn> turns, String thought) {
        public List<Turn> answeredTurns() { return turns.stream().filter(Turn::answered).toList(); }
    }

    public Session read(UUID sessionId, String activity, CurrentUser caller) {
        if (trialAccess != null) trialAccess.check(sessionId, caller);
        List<ConversationRecord> rows = caller == null
                ? records.findTop40BySessionIdAndActivityAndUserIdIsNullOrderByRecordedAtDesc(sessionId, activity)
                : records.findTop40BySessionIdAndActivityAndUserIdOrderByRecordedAtDesc(sessionId, activity, caller.userId());
        List<String> openers = new ArrayList<>();
        List<Turn> turns = new ArrayList<>();
        String thought = "";
        for (ConversationRecord row : rows.stream().sorted(java.util.Comparator.comparing(ConversationRecord::getRecordedAt)).toList()) {
            if (row.getKind() == ConversationRecordKind.ACTIVITY_QUESTION && notBlank(row.getResponseText())) {
                openers.add(row.getResponseText().trim());
            } else if (row.getKind() == ConversationRecordKind.COMPANION_TURN && notBlank(row.getChildText()) && notBlank(row.getResponseText())) {
                turns.add(new Turn(row.getChildText().trim(), row.getResponseText().trim(), !"GENTLE_REDIRECT".equals(row.getRoute())));
            } else if (row.getKind() == ConversationRecordKind.ACTIVITY_THOUGHT && notBlank(row.getChildText())) {
                thought = row.getChildText().trim();
            }
        }
        return new Session(openers, turns, thought);
    }

    private static boolean notBlank(String value) { return value != null && !value.isBlank(); }
}
