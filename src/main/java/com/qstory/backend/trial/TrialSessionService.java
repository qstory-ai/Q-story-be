package com.qstory.backend.trial;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.activity.ActivityContentService;
import com.qstory.backend.activity.CredentialService;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.conversationrecord.ConversationAttribution;
import com.qstory.backend.conversationrecord.ConversationInputMode;
import com.qstory.backend.playsession.service.PlaySessionService;
import com.qstory.backend.reportanalysis.service.ActivityTalkReader;
import com.qstory.backend.story.service.StoryRegistryService;
import com.qstory.backend.storyreport.dto.RecordStoryCompletionRequest;
import com.qstory.backend.storyreport.dto.StoryCompletionSummary;
import com.qstory.backend.storyreport.service.StoryCompletionService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Trial capabilities stay in request bodies/headers, never URLs or analytics identifiers. */
@Service
public class TrialSessionService {
    public static final List<String> ACTIVITIES = List.of("PRE_READING", "REPORTER", "AUTHOR", "ROBOT");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PlaySessionService plays;
    private final StoryRegistryService stories;
    private final StoryCompletionService completions;
    /** 가입하며 가져갈 때 자격증을 아이 이름으로 발급한다. 없으면(단위 테스트) 발급을 건너뛴다. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CredentialService credentials;
    /** 이야기별 활동 문구(작가·박사 이름 칸). 없으면 기본 문구. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ActivityContentService activityContent;
    /** 읽기 전·후 활동 대화(activityTurns). 없으면 빈 배열. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ActivityTalkReader activityTalk;

    public TrialSessionService(JdbcTemplate jdbc, ObjectMapper json, PlaySessionService plays,
            StoryRegistryService stories, StoryCompletionService completions) {
        this.jdbc = jdbc; this.json = json; this.plays = plays; this.stories = stories; this.completions = completions;
    }

    public record Trial(UUID id, UUID beta, String story, UUID owner, String hash, String reading, long readingRevision) {}

    @Transactional
    public Map<String, Object> open(UUID id, String token, UUID beta, String story, CurrentUser caller) {
        String hash = tokenHash(token);
        // Serialize idempotent creation as well as retries after a lost response.
        jdbc.queryForList("select pg_advisory_xact_lock(hashtextextended(?, 0))", id.toString());
        Trial existing = find(id, false);
        if (existing == null) {
            if (caller != null || beta == null || story == null) throw invalid();
            stories.resolveCompanionChatContext(story, "PRE-READING", null, null);
            if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from play_session where id=?)", Boolean.class, id))) throw missing();
            var body = json.createObjectNode().put("storyId", story).put("betaSessionId", beta.toString());
            body.putArray("turns");
            plays.appendTurns(null, id, body);
            jdbc.update("insert into trial_session(id,token_hash,beta_session_id,story_id) values (?,?,?,?)", id, hash, beta, story);
            for (String activity : ACTIVITIES) {
                UUID session = UUID.randomUUID();
                jdbc.update("insert into activity_session(id,story_id,activity,status,started_at) values (?,?,?,'NOT_STARTED',now())", session, story, activity);
                jdbc.update("insert into trial_activity(session_id,trial_id,activity) values (?,?,?)", session, id, activity);
            }
        } else {
            authorize(existing, token, caller);
            if (!Objects.equals(story, existing.story())) throw missing();
        }
        return view(require(id, token, caller, false));
    }

    @Transactional
    public void checkpoint(UUID id, String token, String activity, long revision, JsonNode snapshot, CurrentUser caller) {
        Trial trial = require(id, token, caller, true);
        validateSnapshot(activity, revision, snapshot);
        jdbc.update("update play_session set updated_at=now() where id=?", id);
        jdbc.update("update trial_session set updated_at=now() where id=?", id);
        String data = snapshot.toString();
        if ("READING".equals(activity)) {
            int changed = jdbc.update("update trial_session set reading=cast(? as jsonb),reading_revision=?,updated_at=now() where id=? and reading_revision < ?", data, revision, id, revision);
            if (changed > 0 && snapshot.path("turns").isArray()) {
                JsonNode turns = snapshot.path("turns");
                for (int offset = 0; offset < turns.size(); offset += 50) {
                    var batch = json.createObjectNode().put("storyId", trial.story()).put("betaSessionId", trial.beta().toString());
                    var slice = batch.putArray("turns");
                    for (int i = offset; i < Math.min(offset + 50, turns.size()); i++) slice.add(turns.get(i));
                    plays.appendTrialTurns(caller, id, token, batch);
                }
            }
            return;
        }
        int changed = jdbc.update("update trial_activity set checkpoint=cast(? as jsonb),revision=? where trial_id=? and activity=? and revision < ?", data, revision, id, activity, revision);
        if (changed == 0) return;
        boolean complete = snapshot.path("completed").asBoolean(false);
        jdbc.update("update activity_session set status=case when ? then 'FINISHED' when status='NOT_STARTED' then 'IN_PROGRESS' else status end, "
                + "finished_at=case when ? then coalesce(finished_at,now()) else finished_at end where id=(select session_id from trial_activity where trial_id=? and activity=?)",
                complete, complete, trial.id(), activity);
    }

    static void validateSnapshot(String activity, long revision, JsonNode snapshot) {
        if ((!"READING".equals(activity) && !ACTIVITIES.contains(activity)) || revision < 1 || revision > 9_007_199_254_740_991L
                || snapshot == null || !snapshot.isObject() || snapshot.toString().getBytes(StandardCharsets.UTF_8).length > 131072) throw invalid();
        // Photos/audio are handled by their existing private storage APIs, never by trial checkpoints.
        if (snapshot.toString().contains("data:image/") || snapshot.toString().contains("data:audio/")) throw invalid();
    }

    @Transactional
    public Map<String, Object> claim(UUID id, String token, UUID childId, CurrentUser caller) {
        if (caller == null || caller.role() != Role.PARENT) throw invalid();
        Trial trial = require(id, token, caller, true);
        if (trial.owner() == null) {
            int linked = jdbc.update("update play_session set user_id=? where id=? and (user_id is null or user_id=?)", caller.userId(), id, caller.userId());
            if (linked != 1) throw missing();
            jdbc.update("update trial_session set user_id=?,updated_at=now() where id=?", caller.userId(), id);
            jdbc.update("update activity_session set user_id=?,user_role=? where id in (select session_id from trial_activity where trial_id=?) and user_id is null", caller.userId(), caller.role().name(), id);
            for (String table : List.of("conversation_record", "activity_work")) {
                jdbc.update("update " + table + " set user_id=?,user_role=? where user_id is null and (session_id=? or session_id in (select session_id from trial_activity where trial_id=?))", caller.userId(), caller.role().name(), id, id);
            }
            jdbc.update("update credential_issue set user_id=? where user_id is null and session_id in (select session_id from trial_activity where trial_id=?)", caller.userId(), id);
        }
        String childName = childId == null ? null : childName(childId, caller);
        JsonNode reading = parse(trial.reading());
        StoryCompletionSummary completion = null;
        if (reading.path("state").hasNonNull("status") && !"idle".equals(reading.path("state").path("status").asText())) {
            List<Map<String, Object>> outcomes = json.convertValue(reading.path("questionOutcomes").isArray() ? reading.path("questionOutcomes") : json.createArrayNode(), new com.fasterxml.jackson.core.type.TypeReference<>() {});
            completion = completions.record(caller, new RecordStoryCompletionRequest(trial.story(), Math.max(1, reading.path("elapsedSeconds").asInt(1)), outcomes,
                    null, childId, id, null, "complete".equals(reading.path("state").path("status").asText()) ? "COMPLETED" : "EXITED",
                    null, text(reading, "readFromSceneId"), text(reading, "readThroughSceneId"), trial.beta(), "HOME"));
        }
        if (childId != null) claimForChild(trial, childId, childName, caller, completion);
        return Map.of("claimed", true);
    }

    /** 고른 아이가 이 부모의 아이인지 보고 이름을 돌려준다. 남의 아이면 404(완주 기록과 같은 규칙). */
    private String childName(UUID childId, CurrentUser caller) {
        return jdbc.queryForList("select name from parent_child where id=? and parent_id=?", String.class, childId, caller.userId())
                .stream().findFirst()
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "아이 프로필을 찾을 수 없어요.", 404));
    }

    /**
     * 체험 기록을 고른 아이 몫으로 옮긴다(QA 12-23). 체험은 로그인 전이라 활동 결과가 체험 칸(trial_activity.checkpoint.result)에만 있고
     * 아이 활동 기록·자격증·아이 칸(child_id)이 비어 있었다. 그래서 가입 뒤 서재와 리포트의 활동 칸이 비고 자격증은 "나"로 나왔다.
     * 계정으로 활동할 때 남는 것과 같은 행을 만든다. 이 체험의 세션만 건드리고, 다시 불러도 행이 늘지 않는다.
     */
    private void claimForChild(Trial trial, UUID childId, String childName, CurrentUser caller, StoryCompletionSummary completion) {
        UUID id = trial.id();
        String sessions = "select session_id from trial_activity where trial_id=?";
        jdbc.update("update activity_session set child_id=? where child_id is null and user_id=? and id in (" + sessions + ")",
                childId, caller.userId(), id);
        jdbc.update("update activity_work set child_id=? where child_id is null and user_id=? and session_id in (" + sessions + ")",
                childId, caller.userId(), id);
        jdbc.update("update conversation_record set child_id=? where child_id is null and user_id=? and (session_id=? or session_id in (" + sessions + "))",
                childId, caller.userId(), id, id);
        saveChildActivities(trial, childId, completion);
        issueCredentials(trial, childId, childName, caller);
    }

    /**
     * 끝낸 활동 결과를 아이 활동 기록(child_story_activity)으로 남긴다. 내용은 계정 화면이 POST로 보내는 것과 같다(checkpoint.result).
     * readingSessionId를 이 체험 회차로 채워 리포트가 같은 회차 활동으로 바로 찾게 하고, 시각은 완주 기록의 리포트 창 안으로 맞춘다.
     * 같은 아이·이야기·활동·회차 행이 있으면 새로 만들지 않고 내용만 고친다.
     */
    private void saveChildActivities(Trial trial, UUID childId, StoryCompletionSummary completion) {
        record Done(String activity, String result, Instant at) {}
        List<Done> done = jdbc.query("select a.activity, a.checkpoint->'result', coalesce(s.finished_at, s.started_at) from trial_activity a "
                        + "join activity_session s on s.id=a.session_id where a.trial_id=? and jsonb_exists(a.checkpoint,'result') "
                        + "and jsonb_typeof(a.checkpoint->'result')='object' order by s.started_at",
                (rs, n) -> new Done(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()), trial.id());
        for (Done item : done) {
            var payload = (com.fasterxml.jackson.databind.node.ObjectNode) parse(item.result());
            payload.put("readingSessionId", trial.id().toString());
            String body = payload.toString();
            if (body.getBytes(StandardCharsets.UTF_8).length > 16 * 1024) continue; // 계정 저장과 같은 크기 한도
            Instant at = reportTime(item.at(), completion);
            int updated = jdbc.update("update child_story_activity set payload=cast(? as jsonb) where child_id=? and story_id=? and activity_type=? "
                    + "and payload->>'readingSessionId'=?", body, childId, trial.story(), item.activity(), trial.id().toString());
            if (updated == 0) {
                jdbc.update("insert into child_story_activity(id,child_id,story_id,activity_type,payload,created_at) values (?,?,?,?,cast(? as jsonb),?)",
                        UUID.randomUUID(), childId, trial.story(), item.activity(), body, Timestamp.from(at));
            }
        }
    }

    /** 활동 시각을 완주 기록의 리포트 창(읽기 시작 ~ 다 읽은 때) 안으로. 완주 기록이 없으면 활동 시각 그대로. */
    static Instant reportTime(Instant at, StoryCompletionSummary completion) {
        if (completion == null || completion.completedAt() == null) return at;
        Instant end = completion.completedAt();
        Instant start = end.minusSeconds(Math.max(0, completion.durationSeconds() == null ? 0 : completion.durationSeconds()));
        return at.isBefore(start) ? start : at.isAfter(end) ? end : at;
    }

    /**
     * 체험에서 만든 작품마다 자격증을 아이 이름으로 발급한다. 익명 체험의 자격증은 DB에 남지 않고 화면에서 "나"로 그렸다.
     * 이름 칸은 계정 화면과 같다(기자는 "{이름} 기자", 작가·박사는 이야기 문구의 이름 칸, 없으면 "{이름} 작가"·"{이름} 박사").
     * 같은 세션·계정·직업 자격증이 이미 있으면 다시 발급하지 않는다.
     */
    private void issueCredentials(Trial trial, UUID childId, String childName, CurrentUser caller) {
        if (credentials == null) return;
        record Work(UUID id, UUID session, String activity, String title, String layout) {}
        List<Work> works = jdbc.query("select distinct on (w.session_id) w.id, w.session_id, w.activity, w.title, w.layout::text from activity_work w "
                        + "where w.user_id=? and w.session_id in (select session_id from trial_activity where trial_id=?) "
                        + "and w.activity in ('REPORTER','AUTHOR','ROBOT') order by w.session_id, w.created_at desc",
                (rs, n) -> new Work(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5)),
                caller.userId(), trial.id());
        if (works.isEmpty()) return;
        Map<String, Object> copy = activityContent == null ? Map.of() : activityContent.resolve(trial.story());
        String storyTitle = storyTitle(trial.story());
        for (Work work : works) {
            boolean issued = Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from credential_issue where session_id=? and user_id=? and job=? and kind=?)",
                    Boolean.class, work.session(), caller.userId(), work.activity(), CredentialService.LICENSE));
            if (issued) continue;
            long prior = jdbc.queryForObject("select count(distinct session_id) from activity_work where user_id=? and activity=? and child_id=? and session_id<>?",
                    Long.class, caller.userId(), work.activity(), childId, work.session());
            int number = (int) prior + 1;
            JsonNode layout = work.layout() == null ? json.createObjectNode() : parse(work.layout());
            var vars = new LinkedHashMap<String, String>();
            vars.put("owner", ownerName(work.activity(), childName, copy));
            vars.put("title", storyTitle);
            vars.put("count", String.valueOf(number));
            vars.put("ordinal", com.qstory.backend.activity.ActivityWorkController.ordinal(number));
            vars.put("workTitle", work.title() == null ? "" : work.title());
            if ("REPORTER".equals(work.activity())) {
                vars.put("guest", layout.path("guestName").asText(""));
                vars.put("editorComment", layout.path("editorComment").asText(""));
            }
            var attribution = ConversationAttribution.of(work.session(), childId, null, null, ConversationInputMode.TEXT, caller);
            credentials.issue(new CredentialService.Issue(work.activity(), CredentialService.LICENSE, trial.story(), attribution, work.id(), vars));
        }
    }

    /** 계정 화면이 보내는 자격증 이름 칸과 같은 규칙. */
    @SuppressWarnings("unchecked")
    static String ownerName(String activity, String childName, Map<String, Object> copy) {
        String name = childName == null || childName.isBlank() ? "꼬마" : childName.trim();
        String named = switch (activity) {
            case "REPORTER" -> "{name} 기자";
            case "AUTHOR" -> copy.get("AUTHOR") instanceof Map<?, ?> author && author.get("owner") instanceof String value && !value.isBlank()
                    ? value : "{name} 작가";
            default -> copy.get("ROBOT") instanceof Map<?, ?> robot && robot.get("designerNamed") instanceof String value && !value.isBlank()
                    ? value : "{name} 박사";
        };
        return named.replace("{name}", name);
    }

    private String storyTitle(String storyId) {
        try {
            var resolved = stories.resolveCompanionChatContext(storyId, "PRE-READING", null, null);
            return resolved == null || resolved.story() == null || resolved.story().title() == null ? "" : resolved.story().title();
        } catch (RuntimeException unknownStory) {
            return "";
        }
    }

    @Transactional
    public void linkRegistration(UUID registration, UUID trialId, String token) {
        if (trialId == null) return;
        require(trialId, token, null, true);
        jdbc.update("update launch_notification_requests set trial_id=? where id=?", trialId, registration);
    }

    /**
     * 1분 후기를 체험에 잇는다(170). 후기는 익명 제출이라 체험을 못 찾거나 토큰이 틀려도 예외 없이 false만 돌려준다.
     * 예외를 던지면 후기 저장 트랜잭션까지 롤백되기 때문이다. 이미 가입하며 가져간 체험도 토큰이 맞으면 잇는다.
     */
    public boolean linkSurvey(UUID survey, UUID trialId, String token) {
        if (survey == null || trialId == null || token == null || !token.matches("[A-Za-z0-9_-]{40,128}")) return false;
        Trial trial = find(trialId, false);
        if (trial == null || !MessageDigest.isEqual(trial.hash().getBytes(StandardCharsets.US_ASCII), tokenHash(token).getBytes(StandardCharsets.US_ASCII))) return false;
        return jdbc.update("update completion_surveys set trial_id=? where id=?", trialId, survey) == 1;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> forCompletion(UUID completionId, CurrentUser caller) {
        List<UUID> ids = jdbc.queryForList("select t.id from trial_session t join story_completion c on c.session_id=t.id where c.id=? and c.user_id=? and t.user_id=?", UUID.class, completionId, caller.userId(), caller.userId());
        return ids.isEmpty() ? List.of() : activityResults(ids.getFirst());
    }

    private Map<String, Object> view(Trial trial) {
        var result = new LinkedHashMap<String, Object>();
        result.put("id", trial.id()); result.put("storyId", trial.story()); result.put("readingSessionId", trial.id());
        result.put("reading", parse(trial.reading())); result.put("readingRevision", trial.readingRevision());
        result.put("activities", jdbc.query("select a.session_id,a.activity,a.checkpoint::text,a.revision from trial_activity a where trial_id=?", (rs,n) -> Map.of("id",rs.getObject(1),"activity",rs.getString(2),"snapshot",parse(rs.getString(3)),"revision",rs.getLong(4)), trial.id()));
        result.put("turns", trial.owner() == null ? plays.listAnonymousTurns(trial.id()) : plays.listTurns(trial.id(), trial.owner()));
        result.put("results", activityResults(trial.id()));
        // 읽기 전·후 활동 대화. turns(읽기 대화)와 따로 준다. 리포트 분석 근거(evidenceSeqs)가 이 줄을 가리킬 수 있다.
        List<Map<String, Object>> activityTurns = activityTalk == null ? List.of() : activityTalk.forTrial(trial.id(), trial.owner());
        result.put("activityTurns", activityTurns);
        result.put("activityChildLineCount", ActivityTalkReader.childLineCount(activityTurns));
        return result;
    }

    private List<Map<String, Object>> activityResults(UUID id) {
        return jdbc.query("select a.session_id,a.activity,a.checkpoint::text,s.finished_at from trial_activity a join activity_session s on s.id=a.session_id where a.trial_id=? and jsonb_exists(a.checkpoint, 'result') order by s.started_at",
                (rs,n) -> { var row = new LinkedHashMap<String,Object>(); row.put("id",rs.getObject(1)); row.put("activityType",rs.getString(2)); row.put("payload",parse(rs.getString(3)).path("result")); row.put("createdAt",rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant()); return row; }, id);
    }

    private Trial require(UUID id, String token, CurrentUser caller, boolean lock) {
        Trial trial = find(id, lock);
        if (trial == null) throw missing();
        authorize(trial, token, caller);
        return trial;
    }
    private Trial find(UUID id, boolean lock) {
        return jdbc.query("select id,beta_session_id,story_id,user_id,token_hash,reading::text,reading_revision from trial_session where id=?" + (lock ? " for update" : ""),
                (rs,n) -> new Trial(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getString(3),rs.getObject(4,UUID.class),rs.getString(5),rs.getString(6),rs.getLong(7)), id).stream().findFirst().orElse(null);
    }
    static void authorize(Trial trial, String token, CurrentUser caller) {
        if (trial.owner() != null) { if (caller == null || !trial.owner().equals(caller.userId())) throw missing(); return; }
        if (!MessageDigest.isEqual(trial.hash().getBytes(StandardCharsets.US_ASCII), tokenHash(token).getBytes(StandardCharsets.US_ASCII))) throw missing();
    }
    static String tokenHash(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{40,128}")) throw missing();
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private JsonNode parse(String value) { try { return json.readTree(value); } catch (Exception e) { throw new IllegalStateException("Invalid stored trial checkpoint"); } }
    private static String text(JsonNode n, String key) { return n.path(key).isTextual() ? n.path(key).asText() : null; }
    private static ApiException missing() { return ApiException.contractError(ErrorCode.NOT_FOUND,"체험 기록을 찾을 수 없어요.",404); }
    private static ApiException invalid() { return ApiException.contractError(ErrorCode.VALIDATION_FAILED,"체험 기록을 확인해 주세요."); }
}
