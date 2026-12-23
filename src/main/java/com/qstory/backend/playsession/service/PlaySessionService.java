package com.qstory.backend.playsession.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.util.ContactInfoMasker;
import com.qstory.backend.identity.security.CurrentUser;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회차(play_session)와 그 안의 대화 한 줄 한 줄(play_turn)을 저장·조회한다(Q-39, 069). 부모 리포트가 아이 말
 * 원문과 앞뒤 대화를 그대로 보여 주기 위한 기록이다 - AI가 다시 쓴 문장이 아니라 화면에서 실제로 오간 말이다.
 *
 * <p>같은 (session, seq)는 한 번만 들어간다(재전송 멱등). 회차의 주인은 처음 보낸 사용자로 고정되고, 다른
 * 사용자가 같은 session id로 보내면 없는 회차처럼 404를 준다. 아이·학생·수업 id는 호출자 것일 때만 남긴다.
 *
 * <p>랜딩의 데모처럼 로그인 전 플레이도 남긴다(072) - 이때 주인은 베타 세션 id(betaSessionId)다. 같은 베타 세션으로
 * 익명 회차를 이어 쓰던 사람이 로그인한 채 보내면 그 계정이 회차를 가져간다(claim). 한 번 계정에 붙은 회차는 익명으로는
 * 더 쓸 수 없다 - 베타 세션 id만 아는 사람이 아이 기록이 붙은 회차에 줄을 끼워 넣지 못하게 한다.
 */
@Service
public class PlaySessionService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.qstory.backend.trial.TrialActivityAccess trialAccess;

    static final int MAX_TURNS_PER_REQUEST = 50;
    static final int MAX_TEXT = 500;

    private static final Set<String> ROLES = Set.of("CHILD", "CHARACTER", "SYSTEM");
    private static final Set<String> SPEAKERS = Set.of("UNVERIFIED", "GUARDIAN_PROXY", "TEACHER_RELAY");
    private static final Set<String> ENTRY_MODES = Set.of("SPONTANEOUS", "INVITE", "HELP");
    private static final Set<String> INPUT_MODES = Set.of("VOICE", "TEXT");
    private static final Set<String> EVENTS = Set.of(
            "ACTION_CONFIRMED", "ACTION_DECLINED", "INVITE_SKIPPED", "INVITE_CLOSED", "REPLY_FAILED", "STT_FAILED",
            // 질문 초대 시도 장면(db/schema/084): TRY_FAILED = 시도 장면 시작(text = 해 본 것), TRY_ENDED = 장면을 마치고
            // 원래 질문 지점으로 돌아옴(attemptTurns = 장면 안 아이 말 수). 이야기 진행은 그대로다.
            "TRY_FAILED", "TRY_ENDED");
    private static final Set<String> PLAY_SETTINGS = Set.of("HOME", "INDIVIDUAL", "SMALL_GROUP", "WHOLE_CLASS");

    private final JdbcTemplate jdbc;

    public PlaySessionService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A report association is metadata, but must still refer to this caller's same learner and story. */
    @Transactional(readOnly = true)
    public String activityReadingRef(UUID sessionId, CurrentUser caller, String storyId,
            UUID childId, UUID tutorStudentId, UUID lessonId) {
        if (sessionId == null || caller == null) return null;
        var rows = jdbc.queryForList("select id from play_session where id = ? and user_id = ? and story_id = ? "
                + "and child_id is not distinct from cast(? as uuid) "
                + "and tutor_student_id is not distinct from cast(? as uuid) "
                + "and lesson_id is not distinct from cast(? as uuid)", UUID.class,
                sessionId, caller.userId(), storyId, childId, tutorStudentId, lessonId);
        if (rows.isEmpty()) throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "이 활동의 독서 회차를 확인해 주세요.");
        return com.qstory.backend.common.util.ReadingSessionRef.of(sessionId);
    }

    /** 대화 줄을 받아 저장하고, 지금까지 저장된 가장 큰 seq를 돌려준다. */
    @Transactional
    public int appendTurns(CurrentUser caller, UUID sessionId, JsonNode body) {
        if (trialAccess != null) trialAccess.check(sessionId, caller);
        return append(caller, sessionId, body);
    }

    /** Checkpoint retries use the same (session, seq) keys as ordinary turn uploads. */
    @Transactional
    public int appendTrialTurns(CurrentUser caller, UUID sessionId, String token, JsonNode body) {
        if (trialAccess != null) trialAccess.checkToken(sessionId, caller == null ? null : caller.userId(), token);
        return append(caller, sessionId, body);
    }

    private int append(CurrentUser caller, UUID sessionId, JsonNode body) {
        if (body == null || !body.isObject()) {
            throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "요청 형식이 올바르지 않아요.");
        }
        UUID betaSessionId = uuid(body.path("betaSessionId"));
        if (caller == null && betaSessionId == null) {
            throw ApiException.contractError(ErrorCode.UNAUTHENTICATED, "로그인이 필요해요.", 401);
        }
        String storyId = shortText(body.path("storyId"), 64);
        if (storyId == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "storyId가 필요해요.");
        }
        JsonNode turns = body.path("turns");
        if (!turns.isArray() || turns.size() > MAX_TURNS_PER_REQUEST) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "대화는 한 번에 50개까지 보낼 수 있어요.");
        }
        upsertSession(caller, betaSessionId, sessionId, storyId, body);
        Instant now = Instant.now();
        for (JsonNode turn : turns) {
            insertTurn(sessionId, turn, now);
        }
        Integer max = jdbc.queryForObject(
                "select coalesce(max(seq), 0) from play_turn where session_id = ?", Integer.class, sessionId);
        return max == null ? 0 : max;
    }

    /** 기존 회차에 대한 호출자의 권한. */
    enum Access { OWNER, CLAIM, DENIED }

    /**
     * 로그인 호출자는 자기 user_id 회차의 주인이고, 아직 계정이 없는 같은 베타 세션 회차는 가져간다(CLAIM).
     * 익명 호출자는 계정이 없고 베타 세션 id가 같은 회차만 쓴다.
     */
    static Access access(UUID ownerUserId, UUID ownerBetaSessionId, UUID callerUserId, UUID callerBetaSessionId) {
        boolean sameBeta = callerBetaSessionId != null && callerBetaSessionId.equals(ownerBetaSessionId);
        if (callerUserId != null) {
            if (callerUserId.equals(ownerUserId)) return Access.OWNER;
            return ownerUserId == null && sameBeta ? Access.CLAIM : Access.DENIED;
        }
        return ownerUserId == null && sameBeta ? Access.OWNER : Access.DENIED;
    }

    record Owner(UUID userId, UUID betaSessionId) {}

    private List<Owner> owners(UUID sessionId) {
        return jdbc.query(
                "select user_id, beta_session_id from play_session where id = ?",
                (rs, rowNum) -> new Owner(rs.getObject("user_id", UUID.class), rs.getObject("beta_session_id", UUID.class)),
                sessionId);
    }

    private void upsertSession(CurrentUser caller, UUID betaSessionId, UUID sessionId, String storyId, JsonNode body) {
        UUID callerId = caller == null ? null : caller.userId();
        List<Owner> owners = owners(sessionId);
        String contentVersion = shortText(body.path("contentVersion"), 80);
        String readFrom = shortText(body.path("readFromSceneId"), 64);
        String readThrough = shortText(body.path("readThroughSceneId"), 64);
        Timestamp now = Timestamp.from(Instant.now());
        if (owners.isEmpty()) {
            // 아이·학생·수업은 로그인한 호출자 것일 때만 - 익명 데모 회차에는 붙지 않는다.
            jdbc.update(
                    "insert into play_session (id, user_id, beta_session_id, story_id, content_version, child_id, tutor_student_id, "
                            + "lesson_id, read_from_scene_id, read_through_scene_id, started_at, updated_at) "
                            + "values (?,?,?,?,?,?,?,?,?,?,?,?) on conflict (id) do nothing",
                    sessionId, callerId, betaSessionId, storyId, contentVersion,
                    caller == null ? null : ownedChild(caller, uuid(body.path("childId"))),
                    caller == null ? null : ownedStudent(caller, uuid(body.path("tutorStudentId"))),
                    caller == null ? null : ownedLesson(caller, uuid(body.path("lessonId"))),
                    readFrom, readThrough, now, now);
            owners = owners(sessionId);
        }
        Access access = owners.isEmpty()
                ? Access.DENIED
                : access(owners.get(0).userId(), owners.get(0).betaSessionId(), callerId, betaSessionId);
        if (access == Access.DENIED) {
            throw ApiException.contractError(ErrorCode.NOT_FOUND, "회차를 찾을 수 없어요.", 404);
        }
        if (access == Access.CLAIM) {
            // 데모로 시작해 로그인한 뒤 이어 보낸 회차 - 계정에 붙인다. 동시에 다른 계정이 가져갔으면 0행이라 404.
            int claimed = jdbc.update(
                    "update play_session set user_id = ? where id = ? and user_id is null and beta_session_id = ?",
                    callerId, sessionId, betaSessionId);
            if (claimed == 0) {
                throw ApiException.contractError(ErrorCode.NOT_FOUND, "회차를 찾을 수 없어요.", 404);
            }
        }
        if (betaSessionId != null) {
            // 로그인 회차에도 베타 세션을 남겨 두면 화면 녹화·상호작용과 같은 회차로 이어 볼 수 있다.
            jdbc.update("update play_session set beta_session_id = coalesce(beta_session_id, ?) where id = ?",
                    betaSessionId, sessionId);
        }
        // 사용 조건(진입 경로·진행 형태·기기)은 처음 값을 유지한다(Q-40).
        jdbc.update(
                "update play_session set entry_source = coalesce(entry_source, ?), play_setting = coalesce(play_setting, ?), "
                        + "device_platform = coalesce(device_platform, ?), device_browser = coalesce(device_browser, ?), "
                        + "viewport_class = coalesce(viewport_class, ?) where id = ?",
                shortText(body.path("entrySource"), 32), oneOf(body.path("playSetting"), PLAY_SETTINGS, null),
                shortText(body.path("devicePlatform"), 32), shortText(body.path("deviceBrowser"), 32),
                shortText(body.path("viewportClass"), 32), sessionId);
        // 읽은 범위는 앞으로만 넓힌다(처음 장면은 처음 값 유지, 마지막 장면은 새 값).
        jdbc.update(
                "update play_session set content_version = coalesce(?, content_version), "
                        + "read_from_scene_id = coalesce(read_from_scene_id, ?), "
                        + "read_through_scene_id = coalesce(?, read_through_scene_id), updated_at = ? where id = ?",
                contentVersion, readFrom, readThrough, now, sessionId);
    }

    private void insertTurn(UUID sessionId, JsonNode turn, Instant receivedAt) {
        int seq = turn.path("seq").asInt(0);
        String role = upper(turn.path("role"));
        String sceneId = shortText(turn.path("sceneId"), 64);
        if (seq <= 0 || role == null || !ROLES.contains(role) || sceneId == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "대화 줄에 seq·role·sceneId가 필요해요.");
        }
        String speaker = "CHILD".equals(role) ? oneOf(turn.path("speaker"), SPEAKERS, "UNVERIFIED") : null;
        jdbc.update(
                "insert into play_turn (session_id, seq, occurred_at, received_at, scene_id, visual_id, anchor_id, entry_mode, "
                        + "role, speaker, character_speaker_id, text, input_mode, transcript_edited, fixed, help_step, reply_kind, "
                        + "proposed_family_id, reply_audio_played, event, family_id, via_suggestion, suggestion_label, result_visual_id, "
                        + "latency_ms, error_code, attempt_turns, speech_ms) "
                        + "values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) on conflict (session_id, seq) do nothing",
                sessionId, seq, Timestamp.from(occurredAt(turn.path("occurredAt"), receivedAt)), Timestamp.from(receivedAt),
                sceneId, shortText(turn.path("visualId"), 80), shortText(turn.path("anchorId"), 64),
                oneOf(turn.path("entryMode"), ENTRY_MODES, null), role, speaker,
                shortText(turn.path("characterSpeakerId"), 64), childTextMasked(role, longText(turn.path("text"))),
                oneOf(turn.path("inputMode"), INPUT_MODES, null), bool(turn.path("transcriptEdited")),
                bool(turn.path("fixed")), turn.path("helpStep").isInt() ? turn.path("helpStep").asInt() : null,
                shortText(turn.path("replyKind"), 16), shortText(turn.path("proposedFamilyId"), 80),
                bool(turn.path("replyAudioPlayed")), oneOf(turn.path("event"), EVENTS, null),
                shortText(turn.path("familyId"), 80), bool(turn.path("viaSuggestion")),
                shortText(turn.path("suggestionLabel"), 80), shortText(turn.path("resultVisualId"), 80),
                turn.path("latencyMs").isInt() && turn.path("latencyMs").asInt() >= 0 ? turn.path("latencyMs").asInt() : null,
                shortText(turn.path("errorCode"), 60),
                turn.path("attemptTurns").isInt() && turn.path("attemptTurns").asInt() >= 0
                        ? Math.min(turn.path("attemptTurns").asInt(), 50) : null,
                speechMs(role, turn.path("speechMs")));
    }

    /** 아이 줄(CHILD)의 녹음 길이(ms, Q-58) - 아이 줄이 아니거나 값이 없거나 음수면 null, 한 번에 10분을 넘으면 10분으로 자른다. */
    static Integer speechMs(String role, JsonNode node) {
        if (!"CHILD".equals(role) || node == null || !node.isInt() || node.asInt() < 0) return null;
        return Math.min(node.asInt(), MAX_SPEECH_MS);
    }

    /** 한 줄의 녹음 길이 상한 - 아이 한 마디가 10분을 넘을 일은 없고, 멈추지 않은 마이크가 시간을 부풀리지 않게. */
    static final int MAX_SPEECH_MS = 10 * 60 * 1000;

    /**
     * 리포트용 - 회차의 대화 전부를 seq 순으로. 프런트 계약(API-CONTRACT)의 turn 모양 그대로, 빈 값은 뺀다.
     *
     * <p>회차 주인이 ownerUserId일 때만 돌려준다(보안 점검 H1) - 기록에 적힌 회차 id가 남의 회차를 가리켜도(기록을 남긴 사람이
     * 회차 id만 알아낸 경우) 그 대화를 읽지 못한다. 리포트는 기록을 남긴 계정(story_completion.user_id)을 넘긴다.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listTurns(UUID sessionId, UUID ownerUserId) {
        if (sessionId == null || ownerUserId == null) return List.of();
        return jdbc.query(
                "select t.*, r.image_url as result_image_url, r.status as result_image_status from play_turn t join play_session s on s.id = t.session_id "
                        + "left join realtime_image r on ('realtime:' || r.id::text) = t.result_visual_id and r.session_id = s.id and r.story_id = s.story_id and r.kind = 'ATTEMPT' "
                        + "where t.session_id = ? and s.user_id = ? order by t.seq",
                (rs, rowNum) -> turnRow(rs),
                sessionId, ownerUserId);
    }

    /**
     * 로그인하지 않은 데모 회차의 대화 전부(데모 리포트 분석용, demo_report_analysis). 주인이 없는 회차만 읽는다 - 계정으로 옮겨진
     * 회차는 그 계정의 리포트가 맡는다.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listAnonymousTurns(UUID sessionId) {
        if (sessionId == null) return List.of();
        return jdbc.query(
                "select t.*, r.image_url as result_image_url, r.status as result_image_status from play_turn t join play_session s on s.id = t.session_id "
                        + "left join realtime_image r on ('realtime:' || r.id::text) = t.result_visual_id and r.session_id = s.id and r.story_id = s.story_id and r.kind = 'ATTEMPT' "
                        + "where t.session_id = ? and s.user_id is null order by t.seq",
                (rs, rowNum) -> turnRow(rs),
                sessionId);
    }

    /**
     * 이 계정이 이 이야기를 가장 최근에 읽은 회차 중 아이 말이 남은 것. 동화작가가 읽기 기록에서 이어 갈 장면을 고를 때 쓴다.
     * 아이나 학생을 주면 그 아이(학생) 회차만 본다.
     */
    @Transactional(readOnly = true)
    public Optional<UUID> latestSessionWithChildTurns(UUID ownerUserId, String storyId, UUID childId, UUID tutorStudentId) {
        if (ownerUserId == null || storyId == null) return Optional.empty();
        List<Object> args = new ArrayList<>(List.of(ownerUserId, storyId));
        StringBuilder sql = new StringBuilder("select s.id from play_session s where s.user_id = ? and s.story_id = ?");
        if (childId != null) { sql.append(" and s.child_id = ?"); args.add(childId); }
        if (tutorStudentId != null) { sql.append(" and s.tutor_student_id = ?"); args.add(tutorStudentId); }
        sql.append(" and exists (select 1 from play_turn t where t.session_id = s.id and t.role = 'CHILD')"
                + " order by s.updated_at desc limit 1");
        return jdbc.queryForList(sql.toString(), UUID.class, args.toArray()).stream().findFirst();
    }

    /** 데모 회차의 이야기 id - 주인 없는 회차이고 betaSessionId가 맞을 때만(남의 데모 회차 id만 알아서는 못 연다). */
    @Transactional(readOnly = true)
    public Optional<String> anonymousStoryId(UUID sessionId, UUID betaSessionId) {
        if (sessionId == null || betaSessionId == null) return Optional.empty();
        if (trialAccess != null) trialAccess.check(sessionId, null);
        List<String> rows = jdbc.queryForList(
                "select story_id from play_session where id = ? and user_id is null and beta_session_id = ?",
                String.class, sessionId, betaSessionId);
        return rows.stream().findFirst();
    }

    /**
     * 분석을 시작할 때 쓰는 익명 회차 이야기. 읽기 중 질문에 한마디도 안 하면 play_session이 생기지 않아
     * 읽기 전·후 활동에서 한 말이 있어도 분석이 404였다(QA 12-23). 주인 없는 무료체험 회차(trial_session)가 있으면
     * 빈 익명 회차를 만들어 분석 자리를 연다. 대화가 하나도 없으면 분석 워커가 SKIPPED로 끝낸다.
     */
    public Optional<String> anonymousStoryIdForAnalysis(UUID sessionId, UUID betaSessionId) {
        Optional<String> existing = anonymousStoryId(sessionId, betaSessionId);
        if (existing.isPresent()) return existing;
        List<String> trial = jdbc.queryForList(
                "select story_id from trial_session where id = ? and user_id is null and beta_session_id = ?",
                String.class, sessionId, betaSessionId);
        if (trial.isEmpty()) return Optional.empty();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("insert into play_session (id, user_id, beta_session_id, story_id, started_at, updated_at) "
                + "values (?,null,?,?,?,?) on conflict (id) do nothing", sessionId, betaSessionId, trial.get(0), now, now);
        return anonymousStoryId(sessionId, betaSessionId);
    }

    private Map<String, Object> turnRow(ResultSet rs) throws SQLException {
        Map<String, Object> turn = new LinkedHashMap<>();
        turn.put("seq", rs.getInt("seq"));
        turn.put("occurredAt", rs.getTimestamp("occurred_at").toInstant().toString());
        put(turn, "sceneId", rs.getString("scene_id"));
        put(turn, "visualId", rs.getString("visual_id"));
        put(turn, "anchorId", rs.getString("anchor_id"));
        put(turn, "entryMode", rs.getString("entry_mode"));
        put(turn, "role", rs.getString("role"));
        put(turn, "speaker", rs.getString("speaker"));
        put(turn, "characterSpeakerId", rs.getString("character_speaker_id"));
        put(turn, "text", rs.getString("text"));
        put(turn, "inputMode", rs.getString("input_mode"));
        put(turn, "transcriptEdited", (Boolean) rs.getObject("transcript_edited"));
        put(turn, "fixed", (Boolean) rs.getObject("fixed"));
        put(turn, "helpStep", (Integer) rs.getObject("help_step"));
        put(turn, "replyKind", rs.getString("reply_kind"));
        put(turn, "proposedFamilyId", rs.getString("proposed_family_id"));
        put(turn, "replyAudioPlayed", (Boolean) rs.getObject("reply_audio_played"));
        put(turn, "event", rs.getString("event"));
        put(turn, "familyId", rs.getString("family_id"));
        put(turn, "viaSuggestion", (Boolean) rs.getObject("via_suggestion"));
        put(turn, "suggestionLabel", rs.getString("suggestion_label"));
        put(turn, "resultVisualId", rs.getString("result_visual_id"));
        put(turn, "resultImageStatus", rs.getString("result_image_status"));
        if ("READY".equals(rs.getString("result_image_status"))) put(turn, "resultImageUrl", rs.getString("result_image_url"));
        put(turn, "latencyMs", (Integer) rs.getObject("latency_ms"));
        put(turn, "errorCode", rs.getString("error_code"));
        put(turn, "attemptTurns", (Integer) rs.getObject("attempt_turns"));
        put(turn, "speechMs", (Integer) rs.getObject("speech_ms"));
        return turn;
    }

    /**
     * 이 회차가 있고 주인이 ownerUserId인지 - 리포트의 turnsAvailable. 보관 기간이 지나 지워졌거나(회차 행째 지운다) 남의 회차면
     * false라 리포트는 요약으로만 보인다.
     */
    @Transactional(readOnly = true)
    public boolean isOwnedBy(UUID sessionId, UUID ownerUserId) {
        if (sessionId == null || ownerUserId == null) return false;
        return exists("select count(*) from play_session where id = ? and user_id = ?", sessionId, ownerUserId);
    }

    /**
     * 완주 기록에 이을 회차 id(보안 점검 H1). 남의 회차면 null - 기록은 그대로 남기고 회차만 잇지 않는다.
     * <ul>
     *   <li>회차가 아직 없으면(대화 줄이 기록보다 늦게 오는 경우) 그대로 잇는다 - 나중에 처음 보낸 사람이 주인이 되고, 읽을 때
     *   (listTurns·isOwnedBy) 기록 주인과 같은지 다시 본다.</li>
     *   <li>호출자 회차면 잇는다.</li>
     *   <li>아직 계정에 붙지 않은 익명 회차(데모로 읽고 로그인한 뒤 저장)는 같은 베타 세션이면 이 계정으로 가져온다(appendTurns의
     *   CLAIM과 같은 규칙). 베타 세션을 모르면 잇기만 하고 가져오지 않는다 - 주인이 정해지기 전에는 대화가 보이지 않는다.</li>
     * </ul>
     */
    @Transactional
    public UUID linkForCompletion(UUID sessionId, UUID callerUserId, UUID callerBetaSessionId) {
        if (sessionId == null || callerUserId == null) return null;
        if (trialAccess != null) trialAccess.checkOwner(sessionId, callerUserId);
        List<Owner> owners = owners(sessionId);
        if (owners.isEmpty()) return sessionId;
        Owner owner = owners.get(0);
        Access access = access(owner.userId(), owner.betaSessionId(), callerUserId, callerBetaSessionId);
        if (access == Access.OWNER) return sessionId;
        if (access == Access.CLAIM) {
            int claimed = jdbc.update(
                    "update play_session set user_id = ? where id = ? and user_id is null and beta_session_id = ?",
                    callerUserId, sessionId, callerBetaSessionId);
            return claimed > 0 ? sessionId : null;
        }
        return owner.userId() == null ? sessionId : null;
    }

    /** 회차 시작 때 남긴 진행 형태(HOME·INDIVIDUAL·SMALL_GROUP·WHOLE_CLASS). 회차가 없거나 값이 없으면 null. */
    @Transactional(readOnly = true)
    public String playSettingOf(UUID sessionId) {
        if (sessionId == null) return null;
        List<String> values = jdbc.queryForList("select play_setting from play_session where id = ?", String.class, sessionId);
        return values.isEmpty() ? null : values.get(0);
    }

    /**
     * 보관 기간이 지난 회차를 대화째 지운다(PlayTurnRetentionScheduler). 회차 행까지 지워야 리포트가 "원문이 지워졌다"
     * (turnsAvailable=false)를 알고 요약으로만 보여 준다.
     */
    @Transactional
    public int deleteSessionsUpdatedBefore(Instant cutoff) {
        return jdbc.update("delete from play_session where updated_at < ?", Timestamp.from(cutoff));
    }

    private UUID ownedChild(CurrentUser caller, UUID childId) {
        if (childId == null) return null;
        return exists("select count(*) from parent_child where id = ? and parent_id = ?", childId, caller.userId()) ? childId : null;
    }

    private UUID ownedStudent(CurrentUser caller, UUID studentId) {
        if (studentId == null) return null;
        return exists("select count(*) from tutor_student where id = ? and tutor_id = ? and deleted_at is null",
                studentId, caller.userId()) ? studentId : null;
    }

    private UUID ownedLesson(CurrentUser caller, UUID lessonId) {
        if (lessonId == null) return null;
        return exists("select count(*) from lesson where id = ? and tutor_id = ?", lessonId, caller.userId()) ? lessonId : null;
    }

    private boolean exists(String sql, Object... args) {
        Integer count = jdbc.queryForObject(sql, Integer.class, args);
        return count != null && count > 0;
    }

    private static void put(Map<String, Object> map, String key, Object value) {
        if (value != null) map.put(key, value);
    }

    private static UUID uuid(JsonNode node) {
        if (node == null || !node.isTextual() || node.asText().isBlank()) return null;
        try {
            return UUID.fromString(node.asText());
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static String upper(JsonNode node) {
        return node != null && node.isTextual() && !node.asText().isBlank() ? node.asText().trim().toUpperCase() : null;
    }

    private static String oneOf(JsonNode node, Set<String> allowed, String fallback) {
        String value = upper(node);
        return value != null && allowed.contains(value) ? value : fallback;
    }

    private static String shortText(JsonNode node, int max) {
        if (node == null || !node.isTextual()) return null;
        String value = node.asText().trim();
        if (value.isEmpty()) return null;
        return value.length() > max ? value.substring(0, max) : value;
    }

    /** 아이 줄의 글은 연락처만 가려 저장한다(ContactInfoMasker) - 리포트에는 나머지 말이 그대로 보인다. */
    private static String childTextMasked(String role, String text) {
        return "CHILD".equals(role) ? ContactInfoMasker.mask(text) : text;
    }

    private static String longText(JsonNode node) {
        return shortText(node, MAX_TEXT);
    }

    private static Boolean bool(JsonNode node) {
        return node != null && node.isBoolean() ? node.asBoolean() : null;
    }

    private static Instant occurredAt(JsonNode node, Instant fallback) {
        if (node == null || !node.isTextual()) return fallback;
        try {
            Instant parsed = Instant.parse(node.asText());
            // 기기 시계가 크게 어긋나면 받은 시각을 쓴다.
            return parsed.isAfter(fallback.plusSeconds(300)) ? fallback : parsed;
        } catch (DateTimeParseException malformed) {
            return fallback;
        }
    }

    /** 테스트·분석용 - 아이 말만. */
    public static List<Map<String, Object>> childTurns(List<Map<String, Object>> turns) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> turn : turns) {
            if ("CHILD".equals(turn.get("role"))) result.add(turn);
        }
        return result;
    }
}
