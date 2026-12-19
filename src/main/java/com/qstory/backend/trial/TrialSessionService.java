package com.qstory.backend.trial;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.playsession.service.PlaySessionService;
import com.qstory.backend.story.service.StoryRegistryService;
import com.qstory.backend.storyreport.dto.RecordStoryCompletionRequest;
import com.qstory.backend.storyreport.service.StoryCompletionService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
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
        JsonNode reading = parse(trial.reading());
        if (reading.path("state").hasNonNull("status") && !"idle".equals(reading.path("state").path("status").asText())) {
            List<Map<String, Object>> outcomes = json.convertValue(reading.path("questionOutcomes").isArray() ? reading.path("questionOutcomes") : json.createArrayNode(), new com.fasterxml.jackson.core.type.TypeReference<>() {});
            completions.record(caller, new RecordStoryCompletionRequest(trial.story(), Math.max(1, reading.path("elapsedSeconds").asInt(1)), outcomes,
                    null, childId, id, null, "complete".equals(reading.path("state").path("status").asText()) ? "COMPLETED" : "EXITED",
                    null, text(reading, "readFromSceneId"), text(reading, "readThroughSceneId"), trial.beta(), "HOME"));
        }
        return Map.of("claimed", true);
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
