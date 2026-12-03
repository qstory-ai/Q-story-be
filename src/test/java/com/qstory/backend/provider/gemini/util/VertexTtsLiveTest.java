package com.qstory.backend.provider.gemini.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.provider.audio.SpeechInput;
import com.qstory.backend.provider.audio.WavPcmUtil;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 명시적으로 켰을 때만 두 번의 유료 호출을 한다. Developer API로 넘어가지 않고 실제 서버 클라이언트를 검증한다. */
@EnabledIfEnvironmentVariable(named = "QSTORY_VERTEX_SMOKE_TEST", matches = "true")
class VertexTtsLiveTest {
    @Test
    void generatesFenrirInBufferedAndStreamingModes() throws Exception {
        var mapper = new ObjectMapper();
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        var gemini = new AppProperties.Gemini(null, "gemini-3.8-flash-tts", null, "Fenrir", null, null,
                System.getenv("GEMINI_VERTEX_SERVICE_ACCOUNT_JSON"), System.getenv("GEMINI_VERTEX_PROJECT_ID"), "global");
        when(config.providers().gemini()).thenReturn(gemini);
        var vertex = new GeminiVertex(config, mapper);
        assertThat(vertex.enabled()).isTrue();
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
        var client = new GeminiTtsClient(http, mapper, config, gemini.ttsModel(), List.of(), true, -17.0, vertex);
        var input = new SpeechInput("안녕! 나는 큐돌이야. 함께 이야기 속으로 떠나 볼까?",
                "A warm, playful Korean reading friend for children. Speak gently and clearly. Read only the supplied dialogue.");
        Path output = Path.of("build", "vertex-smoke");
        Files.createDirectories(output);
        var buffered = client.synthesize(input, "Fenrir", 1, RequestDeadline.startingNow(90_000));
        assertThat(buffered.audio().length).isGreaterThan(24_000);
        Files.write(output.resolve("fenrir-buffered.wav"), buffered.audio());
        try (var stream = client.synthesizeStream(input, "Fenrir", 1, RequestDeadline.startingNow(90_000)).stream()) {
            byte[] pcm = stream.readAllBytes();
            assertThat(pcm.length).isGreaterThan(24_000);
            Files.write(output.resolve("fenrir-streaming.wav"), WavPcmUtil.wrapPcmAsWav(pcm, 24000, 1, 16));
        }
    }
}
