package com.qstory.backend.reportanalysis.service;

import com.qstory.backend.common.util.ReadingSessionRef;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 한 독서 회차에 딸린 읽기 전·후 활동 대화(activity_turn)를 리포트 분석과 상세 화면 모양으로 읽는다.
 *
 * <p>읽기 중 질문에는 답하지 않았어도 읽기 전 대화나 독후 활동에서 말을 많이 한 아이가 있다. 예전에는 분석이 읽기 대화(play_turn)만 봐서
 * "아이가 남긴 말이 없어"로 끝났다(QA 12-23). 활동 줄은 읽기 대화와 섞이지 않게 seq를 SEQ_BASE부터 따로 매기고
 * sceneId를 ACTIVITY_활동이름으로 둔다. 읽기 대화(turns)의 뜻은 바꾸지 않는다.
 *
 * <p>어느 활동이 이 회차 것인지는 이렇게 정한다.
 * <ul>
 *   <li>무료 체험 회차(trial_session.id = 회차 id): 체험이 만든 네 활동 세션(trial_activity).</li>
 *   <li>계정 회차: 독후 활동 결과(activity_work.layout.readingSessionRef)가 이 회차를 가리키는 세션, 그리고 같은 아이가
 *       같은 이야기로 읽기 시작 하루 전부터 다 읽을 때까지 시작한 읽기 전 활동 가운데 가장 늦은 것 하나(화면의 리포트 활동 고르기와 같은 창).</li>
 * </ul>
 * 기록 주인(user_id)이 같은 세션만 읽는다. 익명 체험은 주인이 없는 세션만 읽는다.
 */
@Component
public class ActivityTalkReader {

    /** 활동 줄 seq의 시작. 읽기 대화 seq와 겹치지 않는다(한 회차 읽기 대화는 수백 줄을 넘지 않는다). */
    public static final int SEQ_BASE = 100_000;
    /** 분석 입력이 너무 길어지지 않게 활동 줄은 이만큼까지만 싣는다. */
    static final int MAX_LINES = 120;

    private static final String TURN_COLUMNS = "s.id, s.activity, t.seq, t.question_text, t.question_speaker_id, t.child_text, "
            + "t.reply_text, t.reply_speaker_id, t.input_mode, t.redirected";

    private final JdbcTemplate jdbc;

    public ActivityTalkReader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 계정 기록(story_completion)의 활동 대화. 기록 주인의 세션만. */
    public List<Map<String, Object>> forCompletion(UUID readingSessionId, UUID ownerUserId, String storyId, UUID childId,
            Instant completedAt, Integer durationSeconds) {
        if (readingSessionId == null || ownerUserId == null) return List.of();
        boolean trial = Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from trial_session where id = ?)", Boolean.class, readingSessionId));
        if (trial) return forTrial(readingSessionId, ownerUserId);
        Instant end = completedAt == null ? Instant.now() : completedAt;
        Instant start = end.minusSeconds(Math.max(0, durationSeconds == null ? 0 : durationSeconds)).minus(Duration.ofDays(1));
        List<Row> rows = query("where s.user_id = ? and s.id in ("
                        + "select w.session_id from activity_work w where w.user_id = ? and w.layout ->> 'readingSessionRef' = ? "
                        + "union all (select p.id from activity_session p where p.user_id = ? and p.story_id = ? "
                        + "and p.activity = 'PRE_READING' and p.child_id is not distinct from cast(? as uuid) "
                        + "and p.started_at between ? and ? order by p.started_at desc limit 1))",
                ownerUserId, ownerUserId, ReadingSessionRef.of(readingSessionId), ownerUserId, storyId, childId,
                Timestamp.from(start), Timestamp.from(end));
        return toTurns(rows);
    }

    /** 아직 가입하지 않은 무료 체험(익명) 회차의 활동 대화. */
    public List<Map<String, Object>> forAnonymousTrial(UUID trialId) {
        return forTrial(trialId, null);
    }

    /** 무료 체험 회차의 활동 대화. owner가 null이면 주인 없는 세션만, 아니면 그 사람 세션만. */
    public List<Map<String, Object>> forTrial(UUID trialId, UUID owner) {
        if (trialId == null) return List.of();
        return toTurns(query("join trial_activity a on a.session_id = s.id where a.trial_id = ? "
                + "and s.user_id is not distinct from cast(? as uuid)", trialId, owner));
    }

    /** 활동 대화 가운데 아이가 한 말 수. */
    public static int childLineCount(List<Map<String, Object>> activityTurns) {
        return (int) activityTurns.stream().filter(turn -> "CHILD".equals(turn.get("role"))).count();
    }

    record Row(UUID sessionId, String activity, int seq, String question, String questionSpeaker, String child,
            String reply, String replySpeaker, String inputMode, boolean redirected) {}

    private List<Row> query(String where, Object... args) {
        return jdbc.query("select " + TURN_COLUMNS + " from activity_session s join activity_turn t on t.session_id = s.id "
                        + where + " order by s.started_at, s.id, t.seq",
                (rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getBoolean(10)),
                args);
    }

    /**
     * 활동 턴 하나(들은 질문, 아이 말, 돌아온 말)를 읽기 대화와 같은 줄 모양으로 편다.
     * 들은 질문이 바로 앞 돌아온 말과 같으면(짝짓기 규칙상 흔하다) 두 번 싣지 않는다.
     */
    static List<Map<String, Object>> toTurns(List<Row> rows) {
        List<Map<String, Object>> out = new ArrayList<>();
        int seq = SEQ_BASE;
        UUID session = null;
        String lastCharacterLine = null;
        for (Row row : rows) {
            if (out.size() >= MAX_LINES) break;
            if (!row.sessionId().equals(session)) {
                session = row.sessionId();
                lastCharacterLine = null;
            }
            String sceneId = "ACTIVITY_" + row.activity();
            String question = blankToNull(row.question());
            if (question != null && !question.equals(lastCharacterLine)) {
                out.add(line(++seq, "CHARACTER", sceneId, row.activity(), question, row.questionSpeaker(), null));
                lastCharacterLine = question;
            }
            String child = blankToNull(row.child());
            if (child != null) out.add(line(++seq, "CHILD", sceneId, row.activity(), child, null, row.inputMode()));
            String reply = blankToNull(row.reply());
            if (reply != null && !row.redirected()) {
                out.add(line(++seq, "CHARACTER", sceneId, row.activity(), reply, row.replySpeaker(), null));
                lastCharacterLine = reply;
            }
        }
        return out.size() > MAX_LINES ? out.subList(0, MAX_LINES) : out;
    }

    private static Map<String, Object> line(int seq, String role, String sceneId, String activity, String text,
            String speakerId, String inputMode) {
        Map<String, Object> turn = new LinkedHashMap<>();
        turn.put("seq", seq);
        turn.put("role", role);
        turn.put("sceneId", sceneId);
        turn.put("activity", activity);
        turn.put("text", text);
        if (speakerId != null) turn.put("characterSpeakerId", speakerId);
        if (inputMode != null) turn.put("inputMode", inputMode);
        return turn;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
