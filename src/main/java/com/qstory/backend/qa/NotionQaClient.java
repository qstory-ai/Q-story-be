package com.qstory.backend.qa;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 노션 API(카드 만들기, Status 바꾸기, 최근 바뀐 카드 읽기, 그림 올리기). 토큰은 어디에도 찍지 않는다. */
@Component
public class NotionQaClient {

    static final String API = "https://api.notion.com/v1";
    static final String VERSION = "2022-06-28";
    static final Duration TIMEOUT = Duration.ofSeconds(15);

    /** 노션 카드 하나의 id와 Status 이름. */
    public record Card(String pageId, String status) {}

    public static class NotionException extends RuntimeException {
        public NotionException(String message) { super(message); }
    }

    private final HttpClient http;
    private final ObjectMapper json;

    @Autowired
    public NotionQaClient(ObjectMapper json) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), json);
    }

    NotionQaClient(HttpClient http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    /** 카드를 만들고 페이지 id를 돌려준다. */
    public String create(String token, String databaseId, Map<String, Object> properties, List<Map<String, Object>> children) {
        Map<String, Object> body = Map.of("parent", Map.of("database_id", databaseId), "properties", properties, "children", children);
        return send(token, "POST", "/pages", body).path("id").asText();
    }

    /**
     * 그림 한 장을 노션에 올리고 file_upload id를 돌려준다. 이 id로 카드 본문에 image 블록을 넣는다.
     * 노션 파일 올리기는 두 번 부른다. 올릴 자리를 만들고(POST /file_uploads), 그 자리로 파일을 보낸다(.../send, multipart).
     */
    public String uploadImage(String token, byte[] bytes, String contentType, String filename) {
        String id = send(token, "POST", "/file_uploads", Map.of("filename", filename, "content_type", contentType)).path("id").asText();
        String boundary = "qstory-" + java.util.UUID.randomUUID();
        var body = new java.io.ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        exchange(token, "POST", "/file_uploads/" + id + "/send", "multipart/form-data; boundary=" + boundary,
                HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        return id;
    }

    public void setStatus(String token, String pageId, String status) {
        send(token, "PATCH", "/pages/" + pageId, Map.of("properties", Map.of("Status", Map.of("status", Map.of("name", status)))));
    }

    /** since 이후에 고친 카드. 노션 시각은 분 단위라 호출하는 쪽이 조금 겹쳐서 부른다. */
    public List<Card> editedSince(String token, String databaseId, java.time.Instant since) {
        List<Card> cards = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < 10; page++) {
            Map<String, Object> body = new java.util.LinkedHashMap<>();
            body.put("filter", Map.of("timestamp", "last_edited_time", "last_edited_time", Map.of("on_or_after", since.toString())));
            body.put("page_size", 100);
            if (cursor != null) body.put("start_cursor", cursor);
            JsonNode reply = send(token, "POST", "/databases/" + databaseId + "/query", body);
            for (JsonNode result : reply.path("results")) {
                cards.add(new Card(result.path("id").asText(), result.path("properties").path("Status").path("status").path("name").asText(null)));
            }
            if (!reply.path("has_more").asBoolean(false)) break;
            cursor = reply.path("next_cursor").asText(null);
            if (cursor == null) break;
        }
        return cards;
    }

    private JsonNode send(String token, String method, String path, Object body) {
        String encoded;
        try { encoded = json.writeValueAsString(body); } catch (Exception failure) { throw new NotionException(failure.getClass().getSimpleName()); }
        return exchange(token, method, path, "application/json", HttpRequest.BodyPublishers.ofString(encoded, StandardCharsets.UTF_8));
    }

    private JsonNode exchange(String token, String method, String path, String contentType, HttpRequest.BodyPublisher publisher) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(API + path))
                    .timeout(TIMEOUT)
                    .header("authorization", "Bearer " + token.trim())
                    .header("notion-version", VERSION)
                    .header("content-type", contentType)
                    .method(method, publisher)
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                // 노션 오류 본문에는 토큰이 없다. code만 남긴다.
                String code = json.readTree(response.body()).path("code").asText("unknown");
                throw new NotionException(method + " " + path.replaceAll("/[0-9a-f-]{32,36}", "/{id}") + " status=" + response.statusCode() + " code=" + code);
            }
            return json.readTree(response.body());
        } catch (NotionException failure) {
            throw failure;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new NotionException("interrupted");
        } catch (Exception failure) {
            throw new NotionException(failure.getClass().getSimpleName());
        }
    }
}
