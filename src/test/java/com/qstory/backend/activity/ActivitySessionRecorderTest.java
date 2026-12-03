package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qstory.backend.conversationrecord.ConversationAttribution;
import com.qstory.backend.conversationrecord.ConversationInputMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

/** 질문 · 아이 답 · 돌아온 말이 한 턴으로 짝지어지는지, 다른 사용자의 발화가 섞이지 않는지. */
class ActivitySessionRecorderTest {
    private final Map<UUID, ActivitySession> sessionRows = new HashMap<>();
    private final Map<UUID, ActivityTurn> turnRows = new HashMap<>();
    private ActivitySessionRecorder recorder;
    private final UUID sessionId = UUID.randomUUID();
    private final UUID parentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ActivitySessionRepository sessions = mock(ActivitySessionRepository.class);
        when(sessions.insertIfAbsent(any(), any(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(call -> {
            UUID id = call.getArgument(0);
            if (sessionRows.containsKey(id)) return 0;
            ActivitySession row = new ActivitySession();
            row.setId(id); row.setStoryId(call.getArgument(1)); row.setActivity(call.getArgument(2));
            row.setUserId(call.getArgument(3)); row.setUserRole(call.getArgument(4)); row.setChildId(call.getArgument(5));
            row.setStatus(ActivitySession.IN_PROGRESS); row.setStartedAt(Instant.now());
            sessionRows.put(id, row);
            return 1;
        });
        when(sessions.findByIdForUpdate(any())).thenAnswer(call -> Optional.ofNullable(sessionRows.get(call.<UUID>getArgument(0))));
        when(sessions.save(any())).thenAnswer(call -> call.getArgument(0));
        ActivityTurnRepository turns = mock(ActivityTurnRepository.class);
        when(turns.findTopBySessionIdOrderBySeqDesc(any())).thenAnswer(call -> turnRows.values().stream()
                .filter(turn -> turn.getSessionId().equals(call.getArgument(0)))
                .max(Comparator.comparingInt(ActivityTurn::getSeq)));
        when(turns.save(any())).thenAnswer(call -> {
            ActivityTurn turn = call.getArgument(0);
            turnRows.put(turn.getId(), turn);
            return turn;
        });
        recorder = new ActivitySessionRecorder(sessions, turns, mock(PlatformTransactionManager.class));
    }

    private ConversationAttribution parent() {
        return new ConversationAttribution(sessionId, UUID.randomUUID(), null, null, ConversationInputMode.TEXT, parentId, "PARENT");
    }

    private List<ActivityTurn> ordered() {
        List<ActivityTurn> list = new ArrayList<>(turnRows.values());
        list.sort(Comparator.comparingInt(ActivityTurn::getSeq));
        return list;
    }

    @Test
    void pairsQuestionAnswerAndReplyInOneTurn() {
        var who = parent();
        recorder.question("story", "ROBOT", "qdol", "어떻게 생겼으면 좋겠어?", who);
        recorder.answer("story", "ROBOT", "동그란 로봇", "멋지다!", "qdol", "ANSWER", "VOICE", who);
        recorder.answer("story", "ROBOT", "파란색이야", "파란색 좋아", "qdol", "ANSWER", "TEXT", who);
        recorder.question("story", "ROBOT", "qdol", "무슨 일을 할까?", who);

        List<ActivityTurn> turns = ordered();
        assertThat(turns).hasSize(3);
        assertThat(turns.get(0).getQuestionText()).isEqualTo("어떻게 생겼으면 좋겠어?");
        assertThat(turns.get(0).getChildText()).isEqualTo("동그란 로봇");
        assertThat(turns.get(0).getReplyText()).isEqualTo("멋지다!");
        // 같은 질문에 이어서 한 말은 직전에 들은 말을 질문으로 삼는다.
        assertThat(turns.get(1).getQuestionText()).isEqualTo("멋지다!");
        assertThat(turns.get(1).getChildText()).isEqualTo("파란색이야");
        assertThat(turns.get(2).getQuestionText()).isEqualTo("무슨 일을 할까?");
        assertThat(turns.get(2).getChildText()).isNull();
        assertThat(sessionRows.get(sessionId).getActivity()).isEqualTo("ROBOT");
        assertThat(sessionRows.get(sessionId).getUserId()).isEqualTo(parentId);
    }

    @Test
    void marksRedirectedTurnsAndKeepsThought() {
        var who = parent();
        recorder.answer("story", "REPORTER", "넌 몇 살이야?", "그건 비밀이야", "hansel", "GENTLE_REDIRECT", "TEXT", who);
        recorder.thought("story", "REPORTER", "용감했어", who);
        assertThat(ordered().get(0).isRedirected()).isTrue();
        assertThat(ordered().get(0).getQuestionText()).isNull();
        assertThat(sessionRows.get(sessionId).getThought()).isEqualTo("용감했어");
    }

    @Test
    void ignoresOtherUsersAndOtherActivitiesOnTheSameSession() {
        recorder.question("story", "ROBOT", "qdol", "첫 질문", parent());
        var stranger = new ConversationAttribution(sessionId, null, null, null, ConversationInputMode.TEXT, UUID.randomUUID(), "PARENT");
        recorder.answer("story", "ROBOT", "남의 말", "답", "qdol", "ANSWER", "TEXT", stranger);
        recorder.answer("story", "AUTHOR", "다른 활동", "답", "narrator", "ANSWER", "TEXT", parent());
        assertThat(ordered()).hasSize(1);
        assertThat(ordered().get(0).getChildText()).isNull();
    }

    @Test
    void recordsPreReadingButSkipsMissingSession() {
        var noSession = new ConversationAttribution(null, null, null, null, ConversationInputMode.TEXT, parentId, "PARENT");
        recorder.question("story", "ROBOT", "qdol", "질문", noSession);
        assertThat(sessionRows).isEmpty();
        recorder.question("story", "PRE_READING", "qdol", "질문", parent());
        recorder.answer("story", "PRE_READING", "내 생각", "함께 읽자", "qdol", "ANSWER", "TEXT", parent());
        assertThat(sessionRows).hasSize(1);
        assertThat(ordered()).hasSize(1);
        assertThat(ordered().getFirst().getQuestionText()).isEqualTo("질문");
        assertThat(ordered().getFirst().getChildText()).isEqualTo("내 생각");
    }
}
