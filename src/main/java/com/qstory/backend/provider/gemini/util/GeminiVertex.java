package com.qstory.backend.provider.gemini.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.auth.oauth2.AccessToken;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.auth.oauth2.ServiceAccountCredentials;
import com.qstory.backend.common.util.ServiceAccountJson;
import com.qstory.backend.config.AppProperties;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Gemini TTS를 Vertex AI(Google Cloud) 경로로 부를 때 쓰는 주소와 토큰.
 *
 * <p>AI Studio 키(generativelanguage)는 3.8-flash-tts가 프로젝트당 하루 100회라 운영에서 한도가 찼다(2026-12-03).
 * Vertex는 같은 모델을 종량제로 부르고 하루 요청 수 한도가 없다. 서비스 계정 키(Vertex AI 사용자 역할)로
 * cloud-platform 범위 토큰을 받아 Bearer로 붙인다. 키가 없으면 꺼져 있고 예전처럼 AI Studio 키만 쓴다.
 */
@Component
public class GeminiVertex {

    private static final Logger log = LoggerFactory.getLogger(GeminiVertex.class);
    static final String SCOPE = "https://www.googleapis.com/auth/cloud-platform";

    /** 토큰을 주는 쪽. 테스트에서 바꿔 끼운다. */
    @FunctionalInterface
    interface TokenSource {
        String accessToken() throws IOException;
    }

    private final String projectId;
    private final String location;
    private final TokenSource tokens;

    @Autowired
    public GeminiVertex(AppProperties config, ObjectMapper objectMapper) {
        AppProperties.Gemini gemini = config.providers().gemini();
        String project = null;
        TokenSource source = null;
        String json = ServiceAccountJson.decode(gemini.vertexServiceAccountJson());
        if (gemini.vertexServiceAccountJson() != null && !gemini.vertexServiceAccountJson().isBlank() && json == null) {
            log.warn("gemini-vertex.disabled reason=invalid-service-account detail=not-json-or-base64");
        } else if (json != null) {
            try {
                project = notBlank(gemini.vertexProjectId())
                        ? gemini.vertexProjectId().trim()
                        : objectMapper.readTree(json).path("project_id").asText(null);
                GoogleCredentials credentials = ServiceAccountCredentials
                        .fromStream(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)))
                        .createScoped(List.of(SCOPE));
                source = () -> {
                    synchronized (credentials) {
                        // 만료가 가까울 때만(기본 5분 전) 새로 받는다. 요청마다 토큰 교환을 하지 않는다.
                        credentials.refreshIfExpired();
                        AccessToken token = credentials.getAccessToken();
                        if (token == null || token.getTokenValue() == null) {
                            throw new IOException("no access token");
                        }
                        return token.getTokenValue();
                    }
                };
            } catch (Exception invalid) {
                log.warn("gemini-vertex.disabled reason={}", invalid.getClass().getSimpleName());
                project = null;
                source = null;
            }
        }
        this.projectId = notBlank(project) ? project : null;
        this.tokens = this.projectId == null ? null : source;
        this.location = notBlank(gemini.vertexLocation()) ? gemini.vertexLocation().trim() : "global";
        if (enabled()) {
            // 프로젝트 ID와 위치만 남긴다. 키 내용은 남기지 않는다.
            log.info("gemini-vertex.enabled project={} location={}", projectId, location);
        }
    }

    GeminiVertex(String projectId, String location, TokenSource tokens) {
        this.projectId = projectId;
        this.location = location;
        this.tokens = tokens;
    }

    /** 꺼진 상태. 테스트와 Vertex를 쓰지 않는 인스턴스용. */
    static GeminiVertex disabled() {
        return new GeminiVertex(null, "global", null);
    }

    public boolean enabled() {
        return projectId != null && tokens != null;
    }

    String accessToken() throws IOException {
        return tokens.accessToken();
    }

    /** streaming이면 streamGenerateContent?alt=sse(raw PCM 조각), 아니면 generateContent(WAV 한 번에). */
    URI uri(String model, boolean streaming) {
        String method = streaming ? "streamGenerateContent?alt=sse" : "generateContent";
        return URI.create("https://" + host() + "/v1/projects/" + projectId + "/locations/" + location
                + "/publishers/google/models/" + model + ":" + method);
    }

    /** global은 공용 주소, us·eu 멀티 리전은 rep 주소, 그 밖의 리전은 리전 이름이 앞에 붙는다. */
    private String host() {
        return switch (location) {
            case "global" -> "aiplatform.googleapis.com";
            case "us", "eu" -> "aiplatform." + location + ".rep.googleapis.com";
            default -> location + "-aiplatform.googleapis.com";
        };
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
