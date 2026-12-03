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
 * Vertex Standard PayGo의 공유 용량을 사용한다. 용량 부족/순간 요청 증가 시에는 429가 날 수 있다.
 * 서비스 계정 키 또는 ADC로 cloud-platform 범위 토큰을 받아 Bearer로 붙인다.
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
            throw new IllegalStateException("Invalid GEMINI_VERTEX_SERVICE_ACCOUNT_JSON (expected JSON or base64)");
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
                throw new IllegalStateException("Invalid Vertex service account configuration");
            }
        } else if (notBlank(gemini.vertexProjectId())) {
            project = gemini.vertexProjectId().trim();
            // ADC는 파일/워크로드 인증 모두 지원한다. 앱 시작이나 단위 테스트에서 토큰을 발급하지 않는다.
            source = new AdcTokens();
        }
        this.projectId = notBlank(project) ? project : null;
        this.tokens = this.projectId == null ? null : source;
        this.location = notBlank(gemini.vertexLocation()) ? gemini.vertexLocation().trim() : "global";
        validate(projectId, location);
        if (enabled()) {
            // 프로젝트 ID와 위치만 남긴다. 키 내용은 남기지 않는다.
            log.info("gemini-vertex.enabled project={} location={}", projectId, location);
        }
    }

    GeminiVertex(String projectId, String location, TokenSource tokens) {
        validate(projectId, location);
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
        try {
            String token = tokens.accessToken();
            if (!notBlank(token)) {
                throw new IOException("Empty access token");
            }
            return token;
        } catch (IOException | RuntimeException error) {
            // 인증 라이브러리의 예외에 토큰/키가 포함될 수 있어 원문이나 cause를 전달하지 않는다.
            throw new IOException("Vertex authentication failed");
        }
    }

    /** streaming이면 streamGenerateContent?alt=sse(raw PCM 조각), 아니면 generateContent(WAV 한 번에). */
    URI uri(String model, boolean streaming) {
        if (model == null || !model.matches("[a-zA-Z0-9._-]+")) {
            throw new IllegalArgumentException("Invalid Vertex model ID");
        }
        String method = streaming ? "streamGenerateContent?alt=sse" : "generateContent";
        return URI.create("https://" + host() + "/v1/projects/" + projectId + "/locations/" + location
                + "/publishers/google/models/" + model + ":" + method);
    }

    /** Gemini 3.8 TTS가 지원하는 global/us/eu 주소만 사용한다. */
    private String host() {
        return switch (location) {
            case "global" -> "aiplatform.googleapis.com";
            case "us", "eu" -> "aiplatform." + location + ".rep.googleapis.com";
            default -> throw new IllegalArgumentException("Unsupported Vertex TTS location");
        };
    }

    private static void validate(String project, String location) {
        if (project != null && !project.matches("[a-z][a-z0-9-]{4,61}[a-z0-9]|[0-9]+")) {
            throw new IllegalArgumentException("Invalid Vertex project ID");
        }
        if (!java.util.Set.of("global", "us", "eu").contains(location)) {
            throw new IllegalArgumentException("Vertex TTS location must be global, us or eu");
        }
    }

    private static final class AdcTokens implements TokenSource {
        private GoogleCredentials credentials;

        @Override
        public synchronized String accessToken() throws IOException {
            if (credentials == null) {
                credentials = GoogleCredentials.getApplicationDefault().createScoped(List.of(SCOPE));
            }
            credentials.refreshIfExpired();
            AccessToken token = credentials.getAccessToken();
            return token == null ? null : token.getTokenValue();
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
