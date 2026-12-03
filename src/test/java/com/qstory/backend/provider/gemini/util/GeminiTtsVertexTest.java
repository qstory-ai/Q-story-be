package com.qstory.backend.provider.gemini.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ProviderException;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.provider.audio.SpeechInput;
import com.qstory.backend.provider.audio.WavPcmUtil;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Vertex AI가 켜져 있으면 먼저 Vertex로 부르고, 429·5xx·토큰 실패면 AI Studio 키로 이어서 부른다. */
class GeminiTtsVertexTest {

    private static final String MODEL = "gemini-3.8-flash-tts";
    private static final String VERTEX_URL =
            "https://aiplatform.googleapis.com/v1/projects/qstory-tts/locations/global/publishers/google/models/" + MODEL;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Vertex generateContent 응답 - WAV(RIFF 헤더 포함)를 base64로 준다. */
    private static String vertexAudio(byte[] pcm) {
        byte[] wav = WavPcmUtil.wrapPcmAsWav(pcm, 24_000, 1, 16);
        return "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/wav\",\"data\":\""
                + Base64.getEncoder().encodeToString(wav) + "\"}}]}}]}";
    }

    private static final String KEY_AUDIO = "{\"steps\":[{\"content\":[{\"data\":\"AQIDBA==\"}]}]}";

    @Test
    void callsVertexFirstWithBearerTokenAndVertexVoiceShape() throws Exception {
        List<HttpRequest> sent = new ArrayList<>();
        HttpClient http = http(Map.of("vertex", 200, "main", 200), sent);
        AtomicInteger keyCalls = new AtomicInteger();
        GeminiTtsClient client = client(http, List.of("main"), new GeminiVertex("qstory-tts", "global", () -> "tok"));
        client.setUsageListener(new GeminiTtsUsageListener() {
            @Override
            public void onCall() {
                keyCalls.incrementAndGet();
            }

            @Override
            public void onRateLimited() {}
        });

        var audio = client.synthesize(new SpeechInput("안녕", "warm"), "Leda", 1.0, RequestDeadline.startingNow(30_000));

        assertThat(sent).hasSize(1);
        HttpRequest request = sent.get(0);
        assertThat(request.uri().toString()).isEqualTo(VERTEX_URL + ":generateContent");
        assertThat(request.headers().firstValue("authorization")).contains("Bearer tok");
        assertThat(request.headers().firstValue("x-goog-api-key")).isEmpty();
        assertThat(request.headers().firstValue("X-Vertex-AI-LLM-Request-Type")).contains("shared");
        var body = objectMapper.readTree(GeminiTtsFormatTest.requestBody(request));
        assertThat(body.at("/contents/0/parts/0/text").asText()).isEqualTo("안녕");
        assertThat(body.at("/contents/0/parts/0/speechMetadata/style").asText()).isEqualTo("warm");
        assertThat(body.at("/generationConfig/speechConfig/voiceConfig/voice").asText()).isEqualTo("Leda");
        assertThat(body.at("/generationConfig/responseModalities/0").asText()).isEqualTo("AUDIO");
        // WAV 헤더를 벗긴 PCM을 다시 감싼다 - 소리는 1,2,3,4 그대로.
        byte[] wav = audio.audio();
        assertThat(java.util.Arrays.copyOfRange(wav, wav.length - 4, wav.length)).containsExactly(1, 2, 3, 4);
        // Vertex 호출은 AI Studio 하루 한도 집계에 넣지 않는다.
        assertThat(keyCalls).hasValue(0);
    }

    @Test
    void vertexRateLimitOrServerErrorFallsBackToKeys() throws Exception {
        for (int status : new int[] {429, 503}) {
            List<HttpRequest> sent = new ArrayList<>();
            HttpClient http = http(Map.of("vertex", status, "main", 200), sent);
            GeminiTtsClient client = client(http, List.of("main"), new GeminiVertex("qstory-tts", "global", () -> "tok"));

            client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));

            assertThat(sent).extracting(GeminiTtsVertexTest::route).containsExactly("vertex", "vertex", "vertex", "main");
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404})
    void vertexClientErrorDoesNotFallBack(int status) throws Exception {
        List<HttpRequest> sent = new ArrayList<>();
        HttpClient http = http(Map.of("vertex", status, "main", 200), sent);
        GeminiTtsClient client = client(http, List.of("main"), new GeminiVertex("qstory-tts", "global", () -> "tok"));

        assertThatThrownBy(() -> client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000)))
                .isInstanceOf(ProviderException.class);
        assertThat(sent).extracting(GeminiTtsVertexTest::route).containsExactly("vertex");
    }

    @Test
    void tokenFailureFallsBackToKeys() throws Exception {
        List<HttpRequest> sent = new ArrayList<>();
        HttpClient http = http(Map.of("vertex", 200, "main", 200), sent);
        GeminiTtsClient client = client(http, List.of("main"),
                new GeminiVertex("qstory-tts", "global", () -> { throw new IOException("token"); }));

        client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));

        assertThat(sent).extracting(GeminiTtsVertexTest::route).containsExactly("main");
    }

    @Test
    void vertexAloneWorksWithoutAnyKey() throws Exception {
        List<HttpRequest> sent = new ArrayList<>();
        HttpClient http = http(Map.of("vertex", 429), sent);
        GeminiTtsClient client = client(http, List.of(""), new GeminiVertex("qstory-tts", "global", () -> "tok"));

        // 키가 비어 있으면 빈 키로 부르지 않고 Vertex 결과로 끝난다.
        assertThatThrownBy(() -> client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000)))
                .isInstanceOf(ProviderException.class);
        assertThat(sent).extracting(GeminiTtsVertexTest::route).containsExactly("vertex", "vertex", "vertex");
    }

    @Test
    void disabledVertexKeepsTheKeyPath() throws Exception {
        List<HttpRequest> sent = new ArrayList<>();
        HttpClient http = http(Map.of("main", 200), sent);
        GeminiTtsClient client = client(http, List.of("main"), GeminiVertex.disabled());

        client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));

        assertThat(sent).extracting(GeminiTtsVertexTest::route).containsExactly("main");
    }

    @Test
    void streamingUsesVertexSseEndpoint() throws Exception {
        List<HttpRequest> sent = new ArrayList<>();
        HttpClient http = http(Map.of("vertex", 200, "main", 200), sent);
        GeminiTtsClient client = new GeminiTtsClient(
                http, objectMapper, config(), MODEL, List.of("main"), true, null,
                new GeminiVertex("qstory-tts", "us", () -> "tok"));

        try (InputStream audio = client.synthesizeStream(
                new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000)).stream()) {
            assertThat(audio.readAllBytes()).containsExactly(7, 7);
        }
        assertThat(sent.get(0).uri().toString()).isEqualTo(
                "https://aiplatform.us.rep.googleapis.com/v1/projects/qstory-tts/locations/us/publishers/google/models/"
                        + MODEL + ":streamGenerateContent?alt=sse");
        assertThat(sent.get(0).headers().firstValue("accept")).contains("text/event-stream");
    }

    @Test
    void readsServiceAccountSettings() {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().gemini()).thenReturn(gemini("not-json", null));
        assertThatThrownBy(() -> new GeminiVertex(config, objectMapper)).isInstanceOf(IllegalStateException.class);

        when(config.providers().gemini()).thenReturn(gemini(null, null));
        assertThat(new GeminiVertex(config, objectMapper).enabled()).isFalse();
        assertThat(gemini("{}", null).ttsConfigured()).isTrue();
        assertThat(new AppProperties.Gemini(null, MODEL, null, "Sulafat", null, null, null, null, null).ttsConfigured()).isFalse();
    }

    @Test
    void projectWithAdcEnablesTtsAndPrefetchWithoutApiKeys() {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        var gemini = new AppProperties.Gemini(null, MODEL, null, "Fenrir", null, null, null, "q-story-e9d78", "global");
        when(config.providers().gemini()).thenReturn(gemini);
        assertThat(gemini.ttsConfigured()).isTrue();
        assertThat(gemini.prefetchConfigured()).isTrue();
        assertThat(new GeminiVertex(config, objectMapper).enabled()).isTrue();
    }

    @Test
    void retryAfterAndDeadlineLimitRetries() {
        var headers = HttpHeaders.of(Map.of("Retry-After", List.of("20")), (k, v) -> true);
        assertThat(VertexRetryPolicy.delayMillis(429, headers, 0, RequestDeadline.startingNow(5000))).isEqualTo(-1);
        assertThat(VertexRetryPolicy.delayMillis(429, headers, 0, RequestDeadline.startingNow(30000))).isEqualTo(20000);
        assertThat(VertexRetryPolicy.delayMillis(401, headers, 0, RequestDeadline.startingNow(30000))).isEqualTo(-1);
        assertThat(VertexRetryPolicy.delayMillis(503, headers, 2, RequestDeadline.startingNow(30000))).isEqualTo(-1);
    }

    @Test
    void authenticationErrorsAreRedacted() {
        var vertex = new GeminiVertex("q-story-e9d78", "global", () -> { throw new IOException("private-key"); });
        assertThatThrownBy(vertex::accessToken).isInstanceOf(IOException.class)
                .hasMessage("Vertex authentication failed").hasNoCause();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void capacityRetryCanRecoverWithoutCallingDeveloperApi(boolean streaming) throws Exception {
        List<HttpRequest> sent = new ArrayList<>();
        var status = new java.util.HashMap<>(Map.of("vertex", 429, "main", 200));
        HttpClient http = http(status, sent);
        AtomicInteger calls = new AtomicInteger();
        var vertex = new GeminiVertex("qstory-tts", "global", () -> {
            if (calls.incrementAndGet() == 2) status.put("vertex", 200);
            return "tok";
        });
        var client = new GeminiTtsClient(http, objectMapper, config(), MODEL, List.of("main"), streaming, null, vertex);
        if (streaming) {
            try (var stream = client.synthesizeStream(new SpeechInput("안녕", null), "Fenrir", 1,
                    RequestDeadline.startingNow(10_000)).stream()) {
                assertThat(stream.readAllBytes()).containsExactly(7, 7);
            }
        } else {
            client.synthesize(new SpeechInput("안녕", null), "Fenrir", 1, RequestDeadline.startingNow(10_000));
        }
        assertThat(sent).extracting(GeminiTtsVertexTest::route).containsExactly("vertex", "vertex");
    }

    private static AppProperties.Gemini gemini(String serviceAccount, String location) {
        return new AppProperties.Gemini(null, MODEL, null, "Sulafat", null, null, serviceAccount, null, location);
    }

    private AppProperties config() {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().gemini().ttsVoice()).thenReturn("Sulafat");
        return config;
    }

    private GeminiTtsClient client(HttpClient http, List<String> keys, GeminiVertex vertex) {
        return new GeminiTtsClient(http, objectMapper, config(), MODEL, keys, false, null, vertex);
    }

    private static String route(HttpRequest request) {
        return request.headers().firstValue("x-goog-api-key").orElse("vertex");
    }

    /** route별 상태 코드. 스트리밍 요청이면 SSE 조각(7,7)을, 아니면 route에 맞는 JSON을 준다. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static HttpClient http(Map<String, Integer> statusByRoute, List<HttpRequest> sent) throws Exception {
        HttpClient http = mock(HttpClient.class);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(call -> {
            HttpRequest request = call.getArgument(0);
            sent.add(request);
            String route = route(request);
            int status = statusByRoute.get(route);
            boolean stream = request.uri().toString().contains("alt=sse");
            String json = status != 200 ? "{\"error\":{}}"
                    : stream ? "data: {\"candidates\":[{\"content\":{\"parts\":[{\"inlineData\":{\"mimeType\":\"audio/l16; rate=24000\",\"data\":\"Bwc=\"}}]}}]}\r\n\r\n"
                    : route.equals("vertex") ? vertexAudio(new byte[] {1, 2, 3, 4}) : KEY_AUDIO;
            byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
            HttpResponse response = mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(status);
            when(response.headers()).thenReturn(HttpHeaders.of(Map.of(), (k, v) -> true));
            when(response.body()).thenReturn(stream ? new ByteArrayInputStream(bytes) : bytes);
            return response;
        });
        return http;
    }
}
