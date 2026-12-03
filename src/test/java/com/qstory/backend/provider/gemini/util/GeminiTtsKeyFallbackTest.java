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
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 기본 키가 429(프로젝트 하루 한도)면 예비 키로 다시 부르고, 이후 요청도 예비 키부터 쓴다. */
class GeminiTtsKeyFallbackTest {

    private static final String AUDIO = "{\"steps\":[{\"content\":[{\"data\":\"AQIDBA==\"}]}]}";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void rateLimitedPrimaryRetriesWithFallbackAndStaysThere() throws Exception {
        List<String> usedKeys = new ArrayList<>();
        HttpClient http = httpByKey(Map.of("main", 429, "backup", 200), usedKeys);
        GeminiTtsClient client = client(http, List.of("main", "backup"));

        client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));
        client.synthesize(new SpeechInput("또 안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));

        assertThat(usedKeys).containsExactly("main", "backup", "backup");
    }

    @Test
    void comesBackToPrimaryWhenFallbackRunsOut() throws Exception {
        List<String> usedKeys = new ArrayList<>();
        Map<String, Integer> status = new java.util.HashMap<>(Map.of("main", 429, "backup", 200));
        HttpClient http = httpByKey(status, usedKeys);
        GeminiTtsClient client = client(http, List.of("main", "backup"));
        client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));

        // 자정(태평양 시간)이 지나 main 한도가 돌아오고 backup이 다 떨어진 경우
        status.put("main", 200);
        status.put("backup", 429);
        client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));

        assertThat(usedKeys).containsExactly("main", "backup", "backup", "main");
    }

    @Test
    void bothKeysRateLimitedFailsAfterOneTryEach() throws Exception {
        List<String> usedKeys = new ArrayList<>();
        HttpClient http = httpByKey(Map.of("main", 429, "backup", 429), usedKeys);
        GeminiTtsClient client = client(http, List.of("main", "backup"));

        assertThatThrownBy(() -> client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000)))
                .isInstanceOf(ProviderException.class);
        assertThat(usedKeys).containsExactly("main", "backup");
    }

    @Test
    void otherErrorsDoNotSwitchKeys() throws Exception {
        List<String> usedKeys = new ArrayList<>();
        HttpClient http = httpByKey(Map.of("main", 500, "backup", 200), usedKeys);
        GeminiTtsClient client = client(http, List.of("main", "backup"));

        assertThatThrownBy(() -> client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000)))
                .isInstanceOf(ProviderException.class);
        assertThat(usedKeys).containsExactly("main");
    }

    @Test
    void fallbackKeyIsOptional() {
        assertThat(gemini("main", null).apiKeys()).containsExactly("main");
        assertThat(gemini("main", " ").apiKeys()).containsExactly("main");
        assertThat(gemini("main", "main").apiKeys()).containsExactly("main");
        assertThat(gemini("main", "backup").apiKeys()).containsExactly("main", "backup");
    }

    @Test
    void fallbackKeysAreCommaSeparatedInOrder() {
        assertThat(gemini("main", "b1, b2 ,,b3").apiKeys()).containsExactly("main", "b1", "b2", "b3");
        assertThat(gemini("main", "b1,main,b1,b2").apiKeys()).containsExactly("main", "b1", "b2");
    }

    @Test
    void rotatesThroughSeveralFallbackKeysInOrder() throws Exception {
        List<String> usedKeys = new ArrayList<>();
        HttpClient http = httpByKey(Map.of("main", 429, "b1", 429, "b2", 200, "b3", 200), usedKeys);
        GeminiTtsClient client = client(http, gemini("main", "b1,b2,b3").apiKeys());

        try {
            client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));
        } catch (ProviderException ignored) {
            // 가짜 응답 본문이 오디오가 아니어도 된다 - 어떤 키를 썼는지만 본다.
        }
        try {
            client.synthesize(new SpeechInput("또", null), null, 1.0, RequestDeadline.startingNow(30_000));
        } catch (ProviderException ignored) {
        }
        // 첫 요청은 main, b1이 429라 b2까지 가고, 다음 요청은 b2부터 시작한다.
        assertThat(usedKeys).containsExactly("main", "b1", "b2", "b2");
    }

    private static AppProperties.Gemini gemini(String key, String fallback) {
        return new AppProperties.Gemini(key, "model", null, "Sulafat", null, fallback, null, null, null);
    }

    private GeminiTtsClient client(HttpClient http, List<String> keys) {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().gemini().ttsVoice()).thenReturn("Sulafat");
        return new GeminiTtsClient(http, objectMapper, config, "gemini-3.8-flash-tts", keys, false, null);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static HttpClient httpByKey(Map<String, Integer> statusByKey, List<String> usedKeys) throws Exception {
        HttpClient http = mock(HttpClient.class);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(call -> {
            String key = call.<HttpRequest>getArgument(0).headers().firstValue("x-goog-api-key").orElseThrow();
            usedKeys.add(key);
            int status = statusByKey.get(key);
            HttpResponse<byte[]> response = mock(HttpResponse.class);
            when(response.statusCode()).thenReturn(status);
            when(response.body()).thenReturn((status == 200 ? AUDIO : "{\"error\":{}}").getBytes(StandardCharsets.UTF_8));
            return (HttpResponse) response;
        });
        return http;
    }
}
