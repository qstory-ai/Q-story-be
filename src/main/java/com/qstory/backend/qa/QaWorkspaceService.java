package com.qstory.backend.qa;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.service.QaAccessService;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QaWorkspaceService {
    public enum Status { UNREVIEWED, ISSUE, RETEST, PASSED }
    public record Screen(String storyId, String storyTitle, String activity, String step, String scenario, String runtimeStage) {}
    public record Message(String role, String text, String at, boolean sample) {}
    /**
     * 제보 한 건. situation(어떤 상황이었는지), environment(기기·브라우저·서버), screenshot(data URL 캡처 한 장)은 12-12에 더했다.
     * 예전 앱은 세 값을 보내지 않는다.
     */
    public record Report(UUID id, Screen screen, String description, List<Message> transcript, String release,
                         String situation, Map<String, String> environment, String screenshot) {
        public Report(UUID id, Screen screen, String description, List<Message> transcript, String release) {
            this(id, screen, description, transcript, release, null, null, null);
        }
    }
    /** 노션 카드에 올릴 캡처 한 장. */
    public record Screenshot(byte[] bytes, String contentType) {}
    public record Review(Status status, int expectedVersion, String release) {}
    public record CheckRequest(Screen screen, Status status, int expectedVersion, String release) {}
    public record Favorite(Screen screen, boolean favorite) {}
    public record Check(String path, Screen screen, Status status, int version, String updatedBy, Instant updatedAt, String release) {}
    public record Issue(UUID id, String path, Screen screen, String description, List<Message> transcript, String release,
                        Status status, int version, String reporter, String updatedBy, Instant createdAt, Instant updatedAt,
                        String situation, Map<String, String> environment, boolean screenshot) {}
    public record Issues(List<Issue> items, boolean hasNext) {}
    public record SavedScreen(String path, Screen screen, boolean favorite, Instant visitedAt) {}
    public record Screens(List<SavedScreen> favorites, List<SavedScreen> recent) {}
    private static final Map<String, Set<String>> STEPS = Map.of(
            "before", Set.of("intro", "prompt", "heard", "reply", "closing1", "closing2", "done"),
            "reading", Set.of("start", "play", "question", "last"),
            "after", Set.of("done", "pick", "reporter", "author", "robot"),
            "author", Set.of("intro", "map", "overview", "plan", "talk", "sceneDone", "theme", "talk2", "ingredients", "scenes", "view", "done", "credential"),
            "reporter", Set.of("request", "who", "angle", "interview", "pass", "thought", "paper", "license", "done"),
            "robot", Set.of("intro", "ask", "ask2", "ask3", "review", "sheet", "confirm", "certificate", "done"),
            // 로그인·회원가입 화면. 책과 상관없어서 FE는 storyId 자리에 ACCOUNT를 넣는다.
            "account", Set.of("login", "signup", "signupParent", "signupParentLogin", "signupParentTerms", "onboardingParent", "signupTutor", "signupOrganization", "reset"));
    /**
     * 앱 화면 둘러보기(pages)는 화면이 자주 늘어서 목록 대신 단계 이름 모양만 본다.
     * 무료 체험 흐름(trial)도 같다. 체험 화면이 바뀌면 단계가 함께 바뀌어서다. trial은 storyId 자리에 실제 책 ID가 온다.
     * 그림책 모험대(adventure)도 같다. 모험 전 화면부터 모험 1·2·3, 리포트까지 단계가 시안에 따라 바뀐다(2027-01-01 지명 요청).
     */
    private static final Set<String> SHAPE_CHECKED = Set.of("pages", "trial", "adventure");
    private static final String PAGE_STEP = "[A-Za-z][A-Za-z0-9]{0,39}";
    private static final Set<String> SCENARIOS = Set.of("normal", "mic-denied", "stt-failed", "reply-delay");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final QaAccessService access;

    public QaWorkspaceService(JdbcTemplate jdbc, ObjectMapper json, QaAccessService access) {
        this.jdbc = jdbc; this.json = json; this.access = access;
    }

    static String path(Screen screen) {
        if (screen == null || screen.storyId() == null || !screen.storyId().matches("[A-Za-z0-9_-]{1,64}")
                || screen.activity() == null || screen.step() == null
                || !(SHAPE_CHECKED.contains(screen.activity()) ? screen.step().matches(PAGE_STEP)
                        : STEPS.getOrDefault(screen.activity(), Set.of()).contains(screen.step()))
                || screen.scenario() == null || !SCENARIOS.contains(screen.scenario())) throw invalid("QA 화면을 확인해 주세요.");
        bounded(screen.storyTitle(), 200, true);
        bounded(screen.runtimeStage(), 80, false);
        if (!screen.scenario().equals("normal") && !switch (screen.activity()) {
            case "before" -> Set.of("prompt", "heard").contains(screen.step());
            case "author" -> Set.of("talk", "talk2").contains(screen.step());
            case "reporter" -> Set.of("interview", "thought").contains(screen.step());
            case "robot" -> Set.of("ask", "ask2", "ask3").contains(screen.step());
            default -> false;
        }) throw invalid("이 화면에서는 오류 상황을 재현할 수 없어요.");
        return "/admin/qa/" + screen.storyId() + "/" + screen.activity() + "?step=" + screen.step()
                + (screen.scenario().equals("normal") ? "" : "&scenario=" + screen.scenario());
    }

    @Transactional(readOnly = true)
    public List<Check> checks(String storyId) {
        access.requireQa();
        return jdbc.query("select c.*, u.display_name as actor from qa_check c join app_user u on u.id=c.updated_by where c.screen->>'storyId'=? order by c.path", this::mapCheck, storyId);
    }

    @Transactional
    public Check check(CheckRequest request) {
        UUID user = access.requireQa().getId();
        if (request == null || request.status() == null || request.expectedVersion() < 0) throw invalid("확인 상태를 선택해 주세요.");
        String path = path(request.screen());
        String release = bounded(request.release(), 100, false);
        ensureCheck(path, request.screen(), user);
        lockCheck(path);
        if (request.status() == Status.PASSED && unresolved(path) > 0) throw invalid("연결된 버그를 먼저 통과 처리해 주세요.");
        int changed = jdbc.update("update qa_check set status=?, version=version+1, updated_by=?, updated_at=now(), release=? where path=? and version=?",
                request.status().name(), user, release, path, request.expectedVersion());
        if (changed != 1) throw conflict();
        return getCheck(path);
    }

    @Transactional(readOnly = true)
    public Issues issues(int page, String storyId, Status status) {
        access.requireQa();
        if (page < 0 || page > 10000) throw invalid("페이지를 확인해 주세요.");
        List<Issue> items = jdbc.query(issueSelect(false) + " where (?='' or i.screen->>'storyId'=?) and (?='' or i.status=?) order by i.created_at desc, i.id limit 31 offset ?",
                this::mapIssue, storyId, storyId, status == null ? "" : status.name(), status == null ? "" : status.name(), page * 30);
        return new Issues(items.stream().limit(30).toList(), items.size() > 30);
    }

    @Transactional(readOnly = true)
    public Issue issue(UUID id) { access.requireQa(); return getIssue(id); }

    @Transactional
    public Issue report(Report request) {
        UUID user = access.requireQa().getId();
        if (request == null || request.id() == null) throw invalid("제보 내용을 확인해 주세요.");
        String path = path(request.screen());
        String description = bounded(request.description(), 4000, true).trim();
        String release = bounded(request.release(), 100, false);
        List<Message> messages = request.transcript() == null ? List.of() : request.transcript();
        if (messages.size() > 100) throw invalid("대화는 100줄까지 첨부할 수 있어요.");
        for (Message message : messages) {
            if (message == null || message.role() == null || !Set.of("CHILD", "CHARACTER", "ERROR").contains(message.role())) throw invalid("대화 형식을 확인해 주세요.");
            bounded(message.text(), 4000, true); bounded(message.at(), 40, false);
        }
        String transcript = encode(messages);
        if (transcript.length() > 64000) throw invalid("첨부 대화가 너무 길어요. 필요한 줄만 골라 주세요.");
        String situation = bounded(request.situation(), 2000, false);
        String environment = environment(request.environment());
        Screenshot screenshot = screenshot(request.screenshot());
        ensureCheck(path, request.screen(), user);
        lockCheck(path);
        // Caller-generated ID makes a retry after a lost response safe and does not expose another reporter's issue.
        int created = jdbc.update("insert into qa_issue(id,path,screen,description,transcript,release,status,reporter_id,updated_by,situation,environment,screenshot,screenshot_type)"
                        + " values (?,?,?::jsonb,?,?::jsonb,?,'ISSUE',?,?,?,?::jsonb,?,?) on conflict (id) do nothing",
                request.id(), path, encode(request.screen()), description, transcript, release, user, user,
                situation.isBlank() ? null : situation.trim(), environment,
                screenshot == null ? null : screenshot.bytes(), screenshot == null ? null : screenshot.contentType());
        if (created == 0) {
            var owner = jdbc.queryForObject("select reporter_id from qa_issue where id=?", UUID.class, request.id());
            if (!user.equals(owner)) throw conflict();
            return getIssue(request.id());
        }
        jdbc.update("update qa_check set status='ISSUE', version=version+1, updated_by=?, updated_at=now(), release=? where path=?", user, release, path);
        return getIssue(request.id());
    }

    @Transactional
    public Issue review(UUID id, Review request) {
        UUID user = access.requireQa().getId();
        if (request == null || request.status() == null || request.status() == Status.UNREVIEWED || request.expectedVersion() < 1) throw invalid("버그 상태를 확인해 주세요.");
        String release = bounded(request.release(), 100, false);
        Issue issue = getIssue(id);
        lockCheck(issue.path()); // Serialize all issue/check updates for the same screen.
        if (jdbc.update("update qa_issue set status=?, version=version+1, updated_by=?, updated_at=now() where id=? and version=?",
                request.status().name(), user, id, request.expectedVersion()) != 1) throw conflict();
        String aggregate = jdbc.queryForObject("select case when bool_or(status='ISSUE') then 'ISSUE' when bool_or(status='RETEST') then 'RETEST' else 'PASSED' end from qa_issue where path=?", String.class, issue.path());
        jdbc.update("update qa_check set status=?, version=version+1, updated_by=?, updated_at=now(), release=? where path=?", aggregate, user, release, issue.path());
        return getIssue(id);
    }

    @Transactional(readOnly = true)
    public Screens screens() {
        UUID user = access.requireQa().getId();
        return new Screens(jdbc.query("select * from qa_screen where user_id=? and favorite order by visited_at desc nulls last, path limit 200", this::savedScreen, user),
                jdbc.query("select * from qa_screen where user_id=? and visited_at is not null order by visited_at desc, path limit 30", this::savedScreen, user));
    }

    @Transactional
    public void visit(Screen screen) {
        UUID user = access.requireQa().getId();
        String path = path(screen);
        jdbc.update("insert into qa_screen(user_id,path,screen,visited_at) values (?,?,?::jsonb,now()) on conflict(user_id,path) do update set screen=excluded.screen, visited_at=now()", user, path, encode(screen));
        jdbc.update("delete from qa_screen where user_id=? and not favorite and path not in (select path from qa_screen where user_id=? order by visited_at desc nulls last limit 30)", user, user);
    }

    @Transactional
    public void favorite(Favorite request) {
        UUID user = access.requireQa().getId();
        if (request == null) throw invalid("저장할 화면을 확인해 주세요.");
        String path = path(request.screen());
        // A per-account lock also keeps the favorite limit exact under concurrent requests.
        jdbc.queryForObject("select id from app_user where id=? for update", UUID.class, user);
        if (request.favorite() && jdbc.queryForObject("select count(*) from qa_screen where user_id=? and favorite and path<>?", Integer.class, user, path) >= 200) {
            throw invalid("즐겨찾기는 200개까지 저장할 수 있어요.");
        }
        jdbc.update("insert into qa_screen(user_id,path,screen,favorite) values (?,?,?::jsonb,?) on conflict(user_id,path) do update set screen=excluded.screen, favorite=excluded.favorite", user, path, encode(request.screen()), request.favorite());
    }

    private void ensureCheck(String path, Screen screen, UUID user) {
        jdbc.update("insert into qa_check(path,screen,status,version,updated_by) values (?,?::jsonb,'UNREVIEWED',0,?) on conflict(path) do nothing", path, encode(screen), user);
    }
    private void lockCheck(String path) { jdbc.queryForObject("select path from qa_check where path=? for update", String.class, path); }
    private int unresolved(String path) { return jdbc.queryForObject("select count(*) from qa_issue where path=? and status<>'PASSED'", Integer.class, path); }
    private Check getCheck(String path) { return jdbc.queryForObject("select c.*, u.display_name as actor from qa_check c join app_user u on u.id=c.updated_by where path=?", this::mapCheck, path); }
    private Issue getIssue(UUID id) {
        return jdbc.query(issueSelect(true) + " where i.id=?", this::mapIssue, id).stream().findFirst()
                .orElseThrow(() -> ApiException.contractError(ErrorCode.VALIDATION_FAILED, "제보를 찾을 수 없어요.", 404));
    }
    private String issueSelect(boolean detail) {
        return "select i.id,i.path,i.screen,i.description," + (detail ? "i.transcript" : "'[]'::jsonb as transcript")
                + ",i.release,i.status,i.version,i.created_at,i.updated_at,i.situation,i.environment::text as environment,(i.screenshot is not null) as has_screenshot"
                + ",r.display_name as reporter,u.display_name as actor from qa_issue i join app_user r on r.id=i.reporter_id join app_user u on u.id=i.updated_by";
    }
    private Check mapCheck(ResultSet rs, int row) throws SQLException {
        return new Check(rs.getString("path"), decode(rs.getString("screen"), Screen.class), Status.valueOf(rs.getString("status")), rs.getInt("version"), rs.getString("actor"), rs.getTimestamp("updated_at").toInstant(), rs.getString("release"));
    }
    private Issue mapIssue(ResultSet rs, int row) throws SQLException {
        return new Issue(rs.getObject("id", UUID.class), rs.getString("path"), decode(rs.getString("screen"), Screen.class), rs.getString("description"), messages(rs.getString("transcript")), rs.getString("release"),
                Status.valueOf(rs.getString("status")), rs.getInt("version"), rs.getString("reporter"), rs.getString("actor"), rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(),
                rs.getString("situation"), environmentOf(rs.getString("environment")), rs.getBoolean("has_screenshot"));
    }
    /** 제보 화면 캡처. 없으면 404. */
    public Screenshot screenshot(UUID id) {
        access.requireQa();
        return jdbc.query("select screenshot, screenshot_type from qa_issue where id=? and screenshot is not null",
                        (rs, row) -> new Screenshot(rs.getBytes("screenshot"), rs.getString("screenshot_type")), id).stream().findFirst()
                .orElseThrow(() -> ApiException.contractError(ErrorCode.VALIDATION_FAILED, "캡처가 없어요.", 404));
    }
    static final int MAX_SCREENSHOT_BYTES = 2 * 1024 * 1024;
    private static final Map<String, String> IMAGE_TYPES = Map.of("image/jpeg", "jpeg", "image/png", "png", "image/webp", "webp");
    /** data:image/jpeg;base64,... 한 장. 형식이 틀리거나 2MB를 넘으면 400. 파일 머리 바이트로 실제 그림인지도 본다. */
    static Screenshot screenshot(String dataUrl) {
        if (dataUrl == null || dataUrl.isBlank()) return null;
        var match = java.util.regex.Pattern.compile("^data:(image/(?:jpeg|png|webp));base64,([A-Za-z0-9+/=]+)$").matcher(dataUrl.strip());
        if (!match.matches()) throw invalid("캡처는 JPEG, PNG, WebP 그림만 올릴 수 있어요.");
        if (match.group(2).length() > MAX_SCREENSHOT_BYTES / 3 * 4 + 4) throw invalid("캡처가 너무 커요. 2MB 이하로 올려 주세요.");
        byte[] bytes;
        try { bytes = java.util.Base64.getDecoder().decode(match.group(2)); } catch (IllegalArgumentException e) { throw invalid("캡처를 읽지 못했어요."); }
        if (bytes.length > MAX_SCREENSHOT_BYTES) throw invalid("캡처가 너무 커요. 2MB 이하로 올려 주세요.");
        String type = match.group(1);
        boolean ok = switch (IMAGE_TYPES.get(type)) {
            case "jpeg" -> bytes.length > 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8;
            case "png" -> bytes.length > 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
            default -> bytes.length > 12 && bytes[0] == 'R' && bytes[1] == 'I' && bytes[8] == 'W' && bytes[9] == 'E';
        };
        if (!ok) throw invalid("캡처 파일 형식이 맞지 않아요.");
        return new Screenshot(bytes, type);
    }
    private static final java.util.regex.Pattern ENV_KEY = java.util.regex.Pattern.compile("^[a-zA-Z][a-zA-Z0-9]{0,29}$");
    /** 접속 환경. 키 20개, 값 500자까지. 비어 있으면 null. */
    private String environment(Map<String, String> environment) {
        if (environment == null || environment.isEmpty()) return null;
        if (environment.size() > 20) throw invalid("접속 환경 정보가 너무 많아요.");
        Map<String, String> clean = new java.util.TreeMap<>();
        environment.forEach((key, value) -> {
            if (key == null || !ENV_KEY.matcher(key).matches()) throw invalid("접속 환경 형식을 확인해 주세요.");
            if (value != null && !value.isBlank()) clean.put(key, bounded(value, 500, false).trim());
        });
        return clean.isEmpty() ? null : encode(clean);
    }
    private Map<String, String> environmentOf(String value) {
        if (value == null) return Map.of();
        try { return json.readValue(value, new TypeReference<Map<String, String>>() {}); } catch (JsonProcessingException e) { return Map.of(); }
    }
    private SavedScreen savedScreen(ResultSet rs, int row) throws SQLException {
        return new SavedScreen(rs.getString("path"), decode(rs.getString("screen"), Screen.class), rs.getBoolean("favorite"), rs.getTimestamp("visited_at") == null ? null : rs.getTimestamp("visited_at").toInstant());
    }
    private String encode(Object value) { try { return json.writeValueAsString(value); } catch (JsonProcessingException e) { throw invalid("내용을 저장할 수 없어요."); } }
    private <T> T decode(String value, Class<T> type) { try { return json.readValue(value, type); } catch (JsonProcessingException e) { throw new IllegalStateException("Invalid QA data", e); } }
    private List<Message> messages(String value) { try { return json.readValue(value, new TypeReference<List<Message>>() {}); } catch (JsonProcessingException e) { throw new IllegalStateException("Invalid QA transcript", e); } }
    private static String bounded(String value, int limit, boolean required) {
        if ((required && (value == null || value.isBlank())) || (value != null && value.length() > limit)) throw invalid("입력 내용의 길이를 확인해 주세요.");
        return value == null ? "" : value;
    }
    private static ApiException invalid(String message) { return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message, 400); }
    private static ApiException conflict() { return ApiException.contractError(ErrorCode.VALIDATION_FAILED, "다른 팀원이 변경했어요. 새로고침 후 다시 확인해 주세요.", 409); }
}
