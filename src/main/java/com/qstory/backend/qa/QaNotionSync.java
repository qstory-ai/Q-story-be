package com.qstory.backend.qa;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.config.QaNotionProperties;
import com.qstory.backend.qa.QaWorkspaceService.Message;
import com.qstory.backend.qa.QaWorkspaceService.Screen;
import com.qstory.backend.qa.QaWorkspaceService.Status;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * QA 제보(qa_issue)와 노션 QA 카드를 양쪽으로 맞춘다. 30초마다 한 번 돈다.
 * <ol>
 *   <li>노션 카드가 없는 새 제보(7일 안)는 카드를 만든다. Status는 개발 대기.</li>
 *   <li>노션에서 Status가 바뀐 카드는 서버 상태를 바꾼다. Done은 통과, 개발 완료 · 검증 필요는 재확인, 나머지는 문제 있음.</li>
 *   <li>QA 페이지에서 상태를 바꾼 제보는 노션 Status를 바꾼다. 통과는 Done, 재확인은 개발 완료 · 검증 필요, 다시 문제 있음은 검증 실패 · 재수정.</li>
 * </ol>
 * notion_status는 마지막으로 노션에서 보았거나 노션에 쓴 Status다. 노션 값이 이것과 다르면 노션에서 바뀐 것이고,
 * 서버 상태가 이것과 맞지 않으면 QA 페이지에서 바뀐 것이다. 둘 다 바뀌었으면 노션 쪽을 따른다.
 * 실패하면 로그만 남기고 다음 회차에 다시 한다. 기존 노션 카드(서버 제보가 없는 카드)는 건드리지 않는다.
 */
@Component
public class QaNotionSync {

    private static final Logger log = LoggerFactory.getLogger(QaNotionSync.class);
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String NEW = "개발 대기";
    static final String RETEST = "개발 완료 · 검증 필요";
    static final String REOPENED = "검증 실패 · 재수정";
    static final String DONE = "Done";

    private final QaNotionProperties properties;
    private final NotionQaClient notion;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    private final Clock clock;
    private Instant pulledUntil;

    @Autowired
    public QaNotionSync(QaNotionProperties properties, NotionQaClient notion, JdbcTemplate jdbc, TransactionTemplate transaction, ObjectMapper json) {
        this(properties, notion, jdbc, transaction, json, Clock.systemUTC());
    }

    QaNotionSync(QaNotionProperties properties, NotionQaClient notion, JdbcTemplate jdbc, TransactionTemplate transaction, ObjectMapper json, Clock clock) {
        this.properties = properties; this.notion = notion; this.jdbc = jdbc; this.transaction = transaction; this.json = json; this.clock = clock;
        // 재시작 동안 노션에서 바뀐 것도 받도록 하루 전부터 읽기 시작한다. 같은 값이면 아무것도 안 바뀐다.
        this.pulledUntil = clock.instant().minus(Duration.ofDays(1));
    }

    /** 노션 Status를 서버 상태로. */
    static Status serverStatus(String notionStatus) {
        if (DONE.equals(notionStatus)) return Status.PASSED;
        if (RETEST.equals(notionStatus)) return Status.RETEST;
        return Status.ISSUE;
    }

    /** 서버 상태가 바뀌었을 때 노션에 쓸 Status. 이미 같은 뜻이면 null(그대로 둔다. 예: In progress는 문제 있음과 같은 뜻). */
    static String notionStatusFor(Status server, String current) {
        if (current != null && serverStatus(current) == server) return null;
        return switch (server) {
            case PASSED -> DONE;
            case RETEST -> RETEST;
            default -> REOPENED;
        };
    }

    @Scheduled(fixedDelayString = "${qstory.qa-notion.interval-ms:30000}", initialDelayString = "${qstory.qa-notion.initial-delay-ms:20000}")
    public synchronized void run() {
        if (!properties.on()) return;
        try {
            createCards();
            pull();
            push();
        } catch (RuntimeException failure) {
            log.warn("qa-notion.failed reason={}", failure.getMessage());
        }
    }

    void createCards() {
        List<UUID> pending = jdbc.queryForList(
                "select id from qa_issue where notion_page_id is null and created_at > now() - interval '7 days' order by created_at limit 20", UUID.class);
        for (UUID id : pending) {
            Map<String, Object> row = jdbc.queryForMap(
                    "select i.screen::text as screen, i.description, i.transcript::text as transcript, i.release, i.status, i.created_at, r.display_name as reporter,"
                            + " i.situation, i.environment::text as environment, i.screenshot, i.screenshot_type"
                            + " from qa_issue i join app_user r on r.id=i.reporter_id where i.id=?", id);
            Status status = Status.valueOf((String) row.get("status"));
            String initial = status == Status.ISSUE ? NEW : notionStatusFor(status, null);
            Map<String, String> environment = environment((String) row.get("environment"));
            String upload = uploadScreenshot(id, (byte[]) row.get("screenshot"), (String) row.get("screenshot_type"));
            Map<String, Object> props = cardProperties(id, decode((String) row.get("screen"), Screen.class), (String) row.get("description"), initial,
                    ((java.sql.Timestamp) row.get("created_at")).toInstant());
            String device = device(environment);
            if (device != null) props.put("환경", Map.of("select", Map.of("name", device)));
            List<Map<String, Object>> body = cardBody(id, decode((String) row.get("screen"), Screen.class), (String) row.get("description"), (String) row.get("reporter"),
                    (String) row.get("release"), messages((String) row.get("transcript")));
            body.addAll(chunks((String) row.get("description"), 1900).size(), details((String) row.get("situation"), environment, upload));
            String pageId = notion.create(properties.token(), properties.databaseId().trim(), props, body);
            jdbc.update("update qa_issue set notion_page_id=?, notion_status=? where id=? and notion_page_id is null", pageId, initial, id);
            log.info("qa-notion.created issue={}", id);
        }
    }

    void pull() {
        Instant startedAt = clock.instant();
        List<NotionQaClient.Card> cards = notion.editedSince(properties.token(), properties.databaseId().trim(), pulledUntil.minus(Duration.ofMinutes(2)));
        for (NotionQaClient.Card card : cards) {
            if (card.status() == null) continue;
            List<Map<String, Object>> rows = jdbc.queryForList("select id, path, status, notion_status from qa_issue where notion_page_id=?", card.pageId());
            if (rows.isEmpty()) continue;
            Map<String, Object> row = rows.get(0);
            if (card.status().equals(row.get("notion_status"))) continue;
            UUID id = (UUID) row.get("id");
            Status target = serverStatus(card.status());
            transaction.executeWithoutResult(tx -> {
                String path = (String) row.get("path");
                jdbc.queryForObject("select path from qa_check where path=? for update", String.class, path);
                boolean changed = !target.name().equals(row.get("status"));
                jdbc.update("update qa_issue set notion_status=?" + (changed ? ", status=?, version=version+1, updated_at=now()" : "") + " where id=?",
                        changed ? new Object[] {card.status(), target.name(), id} : new Object[] {card.status(), id});
                if (changed) {
                    String aggregate = jdbc.queryForObject("select case when bool_or(status='ISSUE') then 'ISSUE' when bool_or(status='RETEST') then 'RETEST' else 'PASSED' end from qa_issue where path=?", String.class, path);
                    jdbc.update("update qa_check set status=?, version=version+1, updated_at=now() where path=?", aggregate, path);
                }
            });
            log.info("qa-notion.pulled issue={} status={}", id, target);
        }
        pulledUntil = startedAt;
    }

    void push() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, status, notion_page_id, notion_status from qa_issue where notion_page_id is not null and updated_at > now() - interval '30 days'");
        for (Map<String, Object> row : rows) {
            String current = (String) row.get("notion_status");
            String next = notionStatusFor(Status.valueOf((String) row.get("status")), current);
            if (next == null) continue;
            notion.setStatus(properties.token(), (String) row.get("notion_page_id"), next);
            jdbc.update("update qa_issue set notion_status=? where id=? and notion_status is not distinct from ?", next, row.get("id"), current);
            log.info("qa-notion.pushed issue={} status={}", row.get("id"), next);
        }
    }

    Map<String, Object> cardProperties(UUID id, Screen screen, String description, String status, Instant createdAt) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("내용", Map.of("title", List.of(text(properties.labelPrefix() + title(description)))));
        props.put("책", Map.of("multi_select", List.of(Map.of("name", book(screen)))));
        props.put("단계", Map.of("multi_select", List.of(Map.of("name", stage(screen)))));
        String activity = activity(screen);
        if (activity != null) props.put("활동·화면", Map.of("select", Map.of("name", activity)));
        props.put("종류", Map.of("select", Map.of("name", "버그")));
        props.put("Status", Map.of("status", Map.of("name", status)));
        props.put("원본", Map.of("url", properties.issueUrl(id.toString())));
        props.put("Date", Map.of("date", Map.of("start", createdAt.atZone(KST).toLocalDate().toString())));
        return props;
    }

    /** 노션 DB 환경 칸의 선택지. 앱이 보낸 device가 이 중 하나면 그대로 고른다. */
    static final java.util.Set<String> DEVICES = java.util.Set.of("Mac/Chrome", "아이패드", "갤럭시탭", "아이폰", "갤럭시폰");

    static String device(Map<String, String> environment) {
        String device = environment.get("device");
        return device != null && DEVICES.contains(device) ? device : null;
    }

    /** 캡처를 노션에 올린다. 실패하면 카드는 그림 없이 만들고 본문에 QA 페이지에서 보라고 적는다. */
    private String uploadScreenshot(UUID id, byte[] bytes, String contentType) {
        if (bytes == null || contentType == null) return null;
        try {
            String extension = contentType.substring(contentType.indexOf('/') + 1).replace("jpeg", "jpg");
            return notion.uploadImage(properties.token(), bytes, contentType, "qa-" + id + "." + extension);
        } catch (RuntimeException failure) {
            log.warn("qa-notion.screenshot-failed issue={} reason={}", id, failure.getMessage());
            return "";
        }
    }

    /** 상황, 캡처, 접속 환경 블록. 설명 바로 다음에 넣는다. */
    List<Map<String, Object>> details(String situation, Map<String, String> environment, String upload) {
        List<Map<String, Object>> blocks = new ArrayList<>();
        if (situation != null && !situation.isBlank()) {
            blocks.add(heading("상황"));
            for (String chunk : chunks(situation, 1900)) blocks.add(paragraph(chunk));
        }
        if (upload != null) {
            blocks.add(heading("화면 캡처"));
            blocks.add(upload.isEmpty() ? paragraph("캡처를 노션에 올리지 못했어요. QA 페이지 제보에서 볼 수 있어요.")
                    : Map.of("object", "block", "type", "image", "image", Map.of("type", "file_upload", "file_upload", Map.of("id", upload))));
        }
        if (!environment.isEmpty()) {
            blocks.add(heading("접속 환경"));
            for (var entry : ENVIRONMENT_LABELS.entrySet()) {
                String value = environment.get(entry.getKey());
                if (value != null && !value.isBlank()) blocks.add(bullet(entry.getValue() + ": " + cut(value, 1900)));
            }
        }
        return blocks;
    }

    private static final Map<String, String> ENVIRONMENT_LABELS = environmentLabels();
    private static Map<String, String> environmentLabels() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("device", "기기");
        labels.put("server", "서버");
        labels.put("host", "접속 주소");
        labels.put("viewport", "화면 크기");
        labels.put("screen", "기기 화면");
        labels.put("pixelRatio", "픽셀 배율");
        labels.put("orientation", "방향");
        labels.put("browser", "브라우저");
        labels.put("os", "운영체제");
        labels.put("userAgent", "User-Agent");
        labels.put("language", "언어");
        labels.put("app", "앱");
        return labels;
    }

    List<Map<String, Object>> cardBody(UUID id, Screen screen, String description, String reporter, String release, List<Message> transcript) {
        List<Map<String, Object>> blocks = new ArrayList<>();
        for (String chunk : chunks(description, 1900)) blocks.add(paragraph(chunk));
        blocks.add(paragraph("화면: " + screenLabel(screen)));
        blocks.add(paragraph("제보한 사람: " + (reporter == null ? "알 수 없음" : reporter)
                + (release == null || release.isBlank() ? "" : " · 버전 " + release)));
        blocks.add(paragraph("QA 페이지 제보: " + properties.issueUrl(id.toString())));
        if (!transcript.isEmpty()) {
            blocks.add(paragraph("첨부한 대화"));
            for (Message message : transcript.stream().limit(30).toList()) {
                String who = switch (message.role()) { case "CHILD" -> "아이"; case "CHARACTER" -> "캐릭터"; default -> "오류"; };
                blocks.add(Map.of("object", "block", "type", "bulleted_list_item",
                        "bulleted_list_item", Map.of("rich_text", List.of(text(who + ": " + cut(message.text(), 1900))))));
            }
        }
        return blocks;
    }

    static String title(String description) {
        String first = description == null ? "" : description.strip().lines().findFirst().orElse("").strip();
        return first.isEmpty() ? "QA 제보" : cut(first, 80);
    }

    /**
     * 노션 책 칸. 선택지 이름이 노션 DB와 같아야 해서 아는 책만 고르고 나머지는 공통으로 둔다.
     * 새 책을 들이면 여기에 한 줄 더한다. 빠뜨리면 그 책 제보가 모두 공통으로 들어간다.
     */
    static String book(Screen screen) {
        String title = screen == null || screen.storyTitle() == null ? "" : screen.storyTitle().replace(" ", "");
        String storyId = screen == null || screen.storyId() == null ? "" : screen.storyId();
        if (title.contains("헨젤") || "HG".equals(storyId)) return "헨젤과 그레텔";
        if (title.contains("자줘")) return "나 대신 좀 자 줘";
        if (title.contains("눈사람") || "SN".equals(storyId)) return "눈사람은 여름에 뭘 할까?";
        return "공통 · 웹사이트";
    }

    static String stage(Screen screen) {
        return switch (screen == null ? "" : screen.activity()) {
            case "before" -> "독서 전";
            case "reading" -> "독서 중";
            case "after", "author", "reporter", "robot" -> "독서 후";
            case "adventure" -> "그림책 모험대";
            default -> "공통";
        };
    }

    static String activity(Screen screen) {
        if (screen == null) return null;
        return switch (screen.activity()) {
            case "before" -> "표지 보며 이야기하기";
            case "reading" -> readingActivity(screen);
            case "author" -> "동화 작가";
            case "reporter" -> "꼬마 기자단";
            case "robot" -> "나만의 로봇";
            case "account" -> "로그인/회원가입";
            case "pages", "trial" -> "웹사이트";
            case "adventure" -> "그림책 모험대";
            default -> null;
        };
    }

    /**
     * 독서 중 화면은 플레이어 상태(runtimeStage 앞부분, 예: awaiting-question:SN-C03)로 가른다.
     * step은 QA에서 처음 고른 단계라서 그 뒤 다른 장면으로 넘어가도 그대로 남는다.
     * 그래서 step만 보면 첫 질문 단계에서 시작한 제보가 모두 질문 개입이 된다.
     * 상태를 모르는 옛 제보만 step을 본다.
     */
    static String readingActivity(Screen screen) {
        String stage = screen.runtimeStage() == null ? "" : screen.runtimeStage();
        int colon = stage.indexOf(':');
        String status = colon < 0 ? stage : stage.substring(0, colon);
        return switch (status) {
            case "awaiting-question", "awaiting-choice", "generating-branch", "playing-response" -> "질문 개입";
            case "idle", "playing-fixed", "complete" -> "낭독";
            default -> "question".equals(screen.step()) ? "질문 개입" : "낭독";
        };
    }

    private static String screenLabel(Screen screen) {
        if (screen == null) return "알 수 없음";
        return (screen.storyTitle() == null ? screen.storyId() : screen.storyTitle()) + " / " + screen.activity() + " / " + screen.step()
                + ("normal".equals(screen.scenario()) ? "" : " / " + screen.scenario());
    }

    private static Map<String, Object> heading(String content) {
        return Map.of("object", "block", "type", "heading_3", "heading_3", Map.of("rich_text", List.of(text(content))));
    }
    private static Map<String, Object> bullet(String content) {
        return Map.of("object", "block", "type", "bulleted_list_item", "bulleted_list_item", Map.of("rich_text", List.of(text(content))));
    }
    private Map<String, String> environment(String value) {
        try { return value == null ? Map.of() : json.readValue(value, new TypeReference<Map<String, String>>() {}); }
        catch (JsonProcessingException e) { return Map.of(); }
    }
    private static Map<String, Object> text(String content) { return Map.of("type", "text", "text", Map.of("content", content)); }
    private static Map<String, Object> paragraph(String content) {
        return Map.of("object", "block", "type", "paragraph", "paragraph", Map.of("rich_text", List.of(text(content))));
    }
    private static String cut(String value, int max) { return value == null ? "" : value.length() <= max ? value : value.substring(0, max - 1) + "…"; }
    static List<String> chunks(String value, int size) {
        List<String> parts = new ArrayList<>();
        String text = value == null ? "" : value;
        for (int i = 0; i < text.length(); i += size) parts.add(text.substring(i, Math.min(text.length(), i + size)));
        if (parts.isEmpty()) parts.add("(내용 없음)");
        return parts;
    }
    private <T> T decode(String value, Class<T> type) {
        try { return json.readValue(value, type); } catch (JsonProcessingException e) { throw new IllegalStateException("Invalid QA screen", e); }
    }
    private List<Message> messages(String value) {
        try { return value == null ? List.of() : json.readValue(value, new TypeReference<List<Message>>() {}); }
        catch (JsonProcessingException e) { return List.of(); }
    }
}
