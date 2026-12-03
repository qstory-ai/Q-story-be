package com.qstory.backend.provider.gemini.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.provider.audio.SpeechInput;
import com.qstory.backend.provider.audio.WavPcmUtil;
import com.qstory.backend.provider.openrouter.SynthesizedAudio;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

/** 3.8 TTS 모델 이전(2026-11-21): 3.8이 주는 WAV는 헤더를 벗기고 3.1이 주는 raw PCM은 그대로 둔다. 모델은 인스턴스마다 정한다. */
class GeminiTtsFormatTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void stripsRiffHeaderToRawPcm() {
        byte[] pcm = {1, 2, 3, 4, 5, 6};
        byte[] wav = WavPcmUtil.wrapPcmAsWav(pcm, 24_000, 1, 16);

        assertThat(GeminiTtsClient.stripWavHeader(wav)).containsExactly(pcm);
    }

    @Test
    void leavesRawPcmUntouched() {
        byte[] pcm = {0, 0, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};

        assertThat(GeminiTtsClient.stripWavHeader(pcm)).isSameAs(pcm);
    }

    @Test
    void readsToEndWhenDataSizeIsUnknown() {
        byte[] pcm = {1, 2, 3, 4};
        byte[] wav = WavPcmUtil.wrapPcmAsWav(pcm, 24_000, 1, 16);
        // 스트리밍 WAV처럼 data 크기 칸을 0으로 바꾼다.
        int dataSize = wav.length - pcm.length - 4;
        Arrays.fill(wav, dataSize, dataSize + 4, (byte) 0);

        assertThat(GeminiTtsClient.stripWavHeader(wav)).containsExactly(pcm);
    }

    @Test
    void synthesizeStripsWavAndUsesTheInstanceModel() throws Exception {
        byte[] pcm = {10, 20, 30, 40};
        // 3.8은 WAV를 준다. 다시 감쌀 때 원래 헤더가 소리 앞에 끼지 않아야 한다.
        String body = "{\"steps\":[{\"type\":\"model_output\",\"content\":[{\"type\":\"audio\",\"mime_type\":\"audio/wav\",\"data\":\""
                + Base64.getEncoder().encodeToString(WavPcmUtil.wrapPcmAsWav(pcm, 24_000, 1, 16)) + "\"}]}]}";
        ArgumentCaptor<HttpRequest> captor = ArgumentCaptor.forClass(HttpRequest.class);
        HttpClient httpClient = httpReturning(body, captor);
        GeminiTtsClient client = new GeminiTtsClient(
                httpClient, objectMapper, config(), "gemini-3.8-flash-tts", "key", false, null);

        SynthesizedAudio audio = client.synthesize(new SpeechInput("안녕", null), null, 1.0, RequestDeadline.startingNow(30_000));

        assertThat(audio.audio()).containsExactly(WavPcmUtil.wrapPcmAsWav(pcm, 24_000, 1, 16));
        JsonNode sent = objectMapper.readTree(requestBody(captor.getValue()));
        assertThat(sent.path("model").asText()).isEqualTo("gemini-3.8-flash-tts");
        assertThat(sent.at("/input/0/content/0/text").asText()).isEqualTo("안녕");
        assertThat(sent.at("/input/0/content/0").has("annotations")).isFalse();
        // 3.1 preview는 mime_type audio/l16을 400으로 거절한다. 되돌려도 깨지지 않게 보내지 않는다.
        assertThat(sent.path("response_format").has("mime_type")).isFalse();
        assertThat(sent.path("generation_config").path("speech_config").get(0).path("voice").asText()).isEqualTo("Sulafat");
    }

    @ParameterizedTest
    @ValueSource(strings = {"gemini-3.8-flash-tts", "gemini-3.8-flash-lite-tts"})
    void onlyDialogueIsSpokenAndEnglishDirectionsAreMetadata(String model) throws Exception {
        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        HttpClient http = httpReturning("{\"steps\":[{\"content\":[{\"data\":\"AQIDBA==\"}]}]}", request);
        GeminiTtsClient client = new GeminiTtsClient(http, objectMapper, config(), model, "key", false, null);
        SpeechInput input = new SpeechInput("내 로봇 이름은 Happy야! 어떤 친구일까?", "Speak warmly and curiously.");

        client.synthesize(input, "Leda", 1.0, RequestDeadline.startingNow(30_000));

        JsonNode sent = objectMapper.readTree(requestBody(request.getValue()));
        JsonNode turn = sent.path("input").get(0);
        assertThat(turn.path("type").asText()).isEqualTo("user_input");
        assertThat(turn.path("content").size()).isEqualTo(1);
        JsonNode content = turn.path("content").get(0);
        assertThat(content.path("type").asText()).isEqualTo("text");
        assertThat(content.path("text").asText()).isEqualTo(input.text());
        assertThat(content.at("/annotations/0/type").asText()).isEqualTo("speech_metadata");
        assertThat(content.at("/annotations/0/style").asText()).isEqualTo(input.style());
        assertThat(sent.at("/generation_config/speech_config/0/voice").asText()).isEqualTo("Leda");
    }

    @Test
    void nonStreamingFallbackKeepsTheSameSpeechMetadata() throws Exception {
        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        HttpClient http = httpReturning("{\"steps\":[{\"content\":[{\"data\":\"AQIDBA==\"}]}]}", request);
        GeminiTtsClient client = new GeminiTtsClient(http, objectMapper, config(), "key", false);
        SpeechInput input = new SpeechInput("표지를 보니 어떤 생각이 들어?", "Warm and curious.");

        try (var audio = client.synthesizeStream(input, null, 1.0, RequestDeadline.startingNow(30_000)).stream()) {
            assertThat(audio.readAllBytes()).containsExactly(1, 2, 3, 4);
        }

        JsonNode sent = objectMapper.readTree(requestBody(request.getValue()));
        assertThat(sent.at("/input/0/content/0/text").asText()).isEqualTo(input.text());
        assertThat(sent.at("/input/0/content/0/annotations/0/style").asText()).isEqualTo(input.style());
    }

    @ParameterizedTest
    @ValueSource(strings = {"gemini-3.1-flash-tts-preview", "gemini-2.5-flash-preview-tts"})
    void olderModelsKeepTheirSupportedPromptFormat(String model) throws Exception {
        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        HttpClient http = httpReturning("{\"steps\":[{\"content\":[{\"data\":\"AQIDBA==\"}]}]}", request);
        GeminiTtsClient client = new GeminiTtsClient(http, objectMapper, config(), model, "key", false, null);

        client.synthesize(new SpeechInput("안녕!", "Warm."), null, 1.0, RequestDeadline.startingNow(30_000));

        JsonNode sent = objectMapper.readTree(requestBody(request.getValue()));
        assertThat(sent.path("input").isTextual()).isTrue();
        assertThat(sent.path("input").asText()).isEqualTo("Warm.\n"
                + "Read the following Korean line aloud exactly as written, in natural Korean, and say nothing else:\n안녕!");
    }

    @Test
    void narrationModelFallsBackToRealtimeModel() {
        assertThat(new AppProperties.Gemini("k", "lite", "flash", "Sulafat", "p", null, null, null, null).narrationTtsModelOrDefault()).isEqualTo("flash");
        assertThat(new AppProperties.Gemini("k", "lite", " ", "Sulafat", "p", null, null, null, null).narrationTtsModelOrDefault()).isEqualTo("lite");
        assertThat(new AppProperties.Gemini("k", "lite", null, "Sulafat", "p", null, null, null, null).narrationTtsModelOrDefault()).isEqualTo("lite");
    }

    private static AppProperties config() {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().gemini().ttsModel()).thenReturn("gemini-3.8-flash-lite-tts");
        when(config.providers().gemini().ttsVoice()).thenReturn("Sulafat");
        return config;
    }

    @SuppressWarnings("unchecked")
    private static HttpClient httpReturning(String body, ArgumentCaptor<HttpRequest> captor) throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        when(httpClient.send(captor.capture(), any(HttpResponse.BodyHandler.class))).thenReturn((HttpResponse) response);
        return httpClient;
    }

    /** HttpRequest의 BodyPublisher에서 보낸 JSON을 꺼낸다. */
    static String requestBody(HttpRequest request) throws Exception {
        StringBuilder text = new StringBuilder();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer item) { text.append(StandardCharsets.UTF_8.decode(item)); }
            @Override public void onError(Throwable throwable) {}
            @Override public void onComplete() {}
        });
        return text.toString();
    }
}
