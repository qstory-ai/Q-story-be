package com.qstory.backend.provider.gemini.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.qstory.backend.provider.audio.SpeechInput;
import com.qstory.backend.common.log.LogEvents;
import com.qstory.backend.provider.ProviderHttp;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qstory.backend.common.error.ProviderErrorCode;
import com.qstory.backend.common.error.ProviderException;
import com.qstory.backend.provider.audio.PcmLoudness;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.provider.audio.WavPcmUtil;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.provider.openrouter.SynthesizedAudio;
import com.qstory.backend.provider.openrouter.SynthesizedAudioStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Gemini TTS를 직접 호출하는 클라이언트. Gemini TTS 모델과 Sulafat 등 프리셋 목소리는
 * Gemini 자체 API 전용이라 OpenRouter를 거치지 않는다.
 *
 * <p>모델은 인스턴스마다 정한다. 기본 인스턴스(실시간 답 음성)는 qstory.providers.gemini.tts-model을,
 * 나레이션 인스턴스(선택지 미리 만들기·관리자 다시 만들기, GeminiTtsConfig)는 narration-tts-model을 쓴다.
 *
 * <p>synthesize()(전체를 한 번에)는 Interactions API를 쓴다. synthesizeStream()은 스트리밍이 켜져 있으면
 * (qstory.voice-streaming.tts) models/{model}:streamGenerateContent?alt=sse로 소리를 만들어지는 대로 내보낸다 -
 * 같은 모델·목소리·입력 문장이라 목소리는 같고, 2026-10 실측으로 첫 소리가 약 1.4초에 온다(전체를 기다리면 8~11초).
 * 호출은 여전히 답 하나에 한 번이다(하루 요청 수 한도 그대로). 꺼져 있으면 예전처럼 전체를 만든 뒤 감싸 보낸다.
 *
 * <p>loudnessTargetLufs가 있으면(qstory.voice-loudness) 두 길 모두 소리를 미리 녹음한 고정 음성과 같은 음량으로 맞춘다
 * (PcmLoudness) - Gemini가 내는 음량은 호출마다 -14.6 ~ -22.5 LUFS로 제각각이라 녹음한 대사 사이에서 튀었다.
 *
 * <p>Vertex AI 서비스 계정 키가 있으면(GeminiVertex) 두 길 모두 Vertex를 먼저 부른다. 같은 모델·목소리·문장이고
 * Standard PayGo 공유 용량을 사용한다. 일시적 429·5xx는 최대 3회 시도한 뒤 AI Studio 예비 키로 이어서 부른다.
 */
@Component
@Primary
public class GeminiTtsClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiTtsClient.class);
    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta/interactions";
    private static final String STREAM_URL_FORMAT =
            "https://generativelanguage.googleapis.com/v1beta/models/%s:streamGenerateContent?alt=sse";
    private static final int FAILURE_BODY_LOG_LIMIT = 500;
    private static final int PCM_SAMPLE_RATE = 24_000;
    private static final int PCM_CHANNELS = 1;
    private static final int PCM_BIT_DEPTH = 16;
    /** routes()에서 Vertex 자리를 나타내는 값. 0 이상은 apiKeys의 순번이다. */
    private static final int VERTEX = -1;

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    /** 앞에서부터 쓰는 키 목록. 지금 키가 429면 다음 키로 다시 부르고, 그 키를 이후 요청에도 계속 쓴다. */
    private final List<String> apiKeys;
    private final AtomicInteger activeKey = new AtomicInteger();
    /** 켜져 있으면 키보다 먼저 부른다. */
    private final GeminiVertex vertex;
    private final String ttsModel;
    private final String ttsVoice;
    private final boolean streaming;
    /** null이면 음량을 맞추지 않는다(Gemini가 준 그대로). */
    private final Double loudnessTargetLufs;
    /** 호출 수 세기(하루 한도 경고) - 기본 키 인스턴스에만 GeminiTtsUsageTracker가 건다. 바로 돌아와야 한다. */
    private volatile GeminiTtsUsageListener usageListener = GeminiTtsUsageListener.NONE;

    /** 기본 키 인스턴스 - 스트리밍·음량 설정은 qstory.voice-streaming / qstory.voice-loudness에서 읽는다. */
    @Autowired
    public GeminiTtsClient(HttpClient httpClient, ObjectMapper objectMapper, AppProperties config, GeminiVertex vertex) {
        this(httpClient, objectMapper, config, config.providers().gemini().ttsModel(), config.providers().gemini().apiKeys(),
                config.voiceStreaming().tts(), config.voiceLoudness().targetOrNull(), vertex);
    }

    /**
     * 같은 모델/목소리 설정에 다른 API 키를 쓰는 인스턴스(prefetch 전용).
     * @param streaming synthesizeStream()이 소리를 만들어지는 대로 내보낼지(qstory.voice-streaming.tts)
     */
    public GeminiTtsClient(
            HttpClient httpClient, ObjectMapper objectMapper, AppProperties config, String apiKey, boolean streaming) {
        this(httpClient, objectMapper, config, apiKey, streaming, null);
    }

    /** @param loudnessTargetLufs 맞출 음량(LUFS) - null이면 맞추지 않는다. */
    public GeminiTtsClient(
            HttpClient httpClient, ObjectMapper objectMapper, AppProperties config, String apiKey, boolean streaming,
            Double loudnessTargetLufs) {
        this(httpClient, objectMapper, config, config.providers().gemini().ttsModel(), apiKey, streaming, loudnessTargetLufs);
    }

    /** @param ttsModel 이 인스턴스가 부를 모델 - 나레이션 인스턴스는 narration-tts-model을 넘긴다. */
    public GeminiTtsClient(
            HttpClient httpClient, ObjectMapper objectMapper, AppProperties config, String ttsModel, String apiKey,
            boolean streaming, Double loudnessTargetLufs) {
        this(httpClient, objectMapper, config, ttsModel, List.of(apiKey == null ? "" : apiKey), streaming, loudnessTargetLufs);
    }

    /** @param apiKeys 앞 키가 429(하루 한도)면 다음 키로 넘어간다 - 다른 Gemini 프로젝트의 키여야 한도가 나뉜다. */
    public GeminiTtsClient(
            HttpClient httpClient, ObjectMapper objectMapper, AppProperties config, String ttsModel, List<String> apiKeys,
            boolean streaming, Double loudnessTargetLufs) {
        this(httpClient, objectMapper, config, ttsModel, apiKeys, streaming, loudnessTargetLufs, GeminiVertex.disabled());
    }

    /** @param vertex 켜져 있으면 키보다 먼저 Vertex AI로 부른다. 그때는 빈 키를 빼서 키 없이 Vertex만 쓸 수도 있다. */
    public GeminiTtsClient(
            HttpClient httpClient, ObjectMapper objectMapper, AppProperties config, String ttsModel, List<String> apiKeys,
            boolean streaming, Double loudnessTargetLufs, GeminiVertex vertex) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.vertex = vertex == null ? GeminiVertex.disabled() : vertex;
        this.apiKeys = this.vertex.enabled()
                ? apiKeys.stream().filter(key -> key != null && !key.isBlank()).toList()
                : List.copyOf(apiKeys);
        this.ttsModel = ttsModel;
        this.ttsVoice = config.providers().gemini().ttsVoice();
        this.streaming = streaming;
        this.loudnessTargetLufs = loudnessTargetLufs;
    }

    public void setUsageListener(GeminiTtsUsageListener listener) {
        this.usageListener = listener == null ? GeminiTtsUsageListener.NONE : listener;
    }

    private byte[] leveled(byte[] pcm) {
        return loudnessTargetLufs == null ? pcm : PcmLoudness.normalize(pcm, PCM_SAMPLE_RATE, loudnessTargetLufs);
    }

    /** speed는 호출부 호환용으로만 받는다 - Gemini Interactions API에 대응 파라미터가 없다. */
    public SynthesizedAudio synthesize(SpeechInput input, String voice, double speed, RequestDeadline deadline) {
        byte[] pcm = leveled(fetchPcm("synthesize", input, voice, deadline));
        byte[] wav = WavPcmUtil.wrapPcmAsWav(pcm, PCM_SAMPLE_RATE, PCM_CHANNELS, PCM_BIT_DEPTH);
        return new SynthesizedAudio(wav, "audio/wav", null);
    }

    /**
     * raw PCM(WAV 헤더 없음) 스트림 - NarrationController가 받는 대로 내보낸다. 스트리밍이 켜져 있으면 첫 오디오
     * 조각이 올 때까지만 기다려 반환하므로, 그 전의 실패(4xx/5xx, 빈 응답)는 예전처럼 예외로 올라가 JSON 실패 응답이
     * 된다. 그 뒤의 실패는 소리가 거기서 끝나는 것으로 나타난다.
     */
    public SynthesizedAudioStream synthesizeStream(SpeechInput input, String voice, double speed, RequestDeadline deadline) {
        if (streaming) {
            return openPcmStream(input, voice, deadline);
        }
        byte[] pcm = leveled(fetchPcm("synthesizeStream", input, voice, deadline));
        return new SynthesizedAudioStream(
                new ByteArrayInputStream(pcm), "audio/pcm", PCM_SAMPLE_RATE, PCM_CHANNELS, PCM_BIT_DEPTH, null);
    }

    private SynthesizedAudioStream openPcmStream(SpeechInput input, String voice, RequestDeadline deadline) {
        long startedAt = System.nanoTime();
        InputStream body = null;
        try {
            Sent<InputStream> sent = send("synthesizeStream", input, voice, deadline, true, HttpResponse.BodyHandlers.ofInputStream());
            HttpResponse<InputStream> response = sent.response();
            String backend = sent.backend();
            body = response.body();
            if (response.statusCode() / 100 != 2) {
                byte[] failureBody = body.readNBytes(FAILURE_BODY_LOG_LIMIT * 4);
                ProviderHttp.logHttpFailure(log, LogEvents.GEMINI_HTTP_FAILED, "synthesizeStream", response.statusCode(), failureBody);
                throw new ProviderException(
                        ProviderErrorCode.GEMINI_TTS_FAILED, "답변 음성을 만들지 못했어요.", response.statusCode() >= 429);
            }
            long[] firstAudioMs = {-1};
            GeminiSsePcmStream pcm = new GeminiSsePcmStream(body, objectMapper, PCM_SAMPLE_RATE, summary ->
                    // 호출 한 번마다 한 줄 - Grafana가 하루 사용량을 한도와 비교한다(synthesize()와 같은 태그). 문장은 남기지 않는다.
                    log.info(LogEvents.GEMINI_TTS_OK + " context=synthesizeStream model={} chars={} audio_bytes={} first_audio_ms={} total_ms={} completed={} backend={}",
                            ttsModel, input.text().length(), summary.audioBytes(), firstAudioMs[0],
                            (System.nanoTime() - startedAt) / 1_000_000, summary.completed(), backend));
            // 소리가 멈춘 채 연결만 남는 경우를 대비해 요청 시간 예산이 끝나면 닫는다 - HttpClient의 timeout은
            // 응답 헤더까지만 적용된다. 닫으면 막혀 있던 read가 끝나고 클라이언트는 받은 데까지 듣는다.
            CompletableFuture.delayedExecutor(Math.max(1, deadline.remaining().toMillis()), TimeUnit.MILLISECONDS)
                    .execute(() -> closeQuietly(pcm));
            if (!pcm.awaitFirstAudio()) {
                closeQuietly(pcm);
                log.warn(LogEvents.GEMINI_TTS_EMPTY_AUDIO + " context=synthesizeStream status={}", response.statusCode());
                throw new ProviderException(ProviderErrorCode.GEMINI_TTS_EMPTY, "답변 음성이 비어 있어요.");
            }
            firstAudioMs[0] = (System.nanoTime() - startedAt) / 1_000_000;
            InputStream audio = loudnessTargetLufs == null
                    ? pcm
                    : PcmLoudness.leveling(pcm, pcm.sampleRate(), loudnessTargetLufs);
            return new SynthesizedAudioStream(audio, "audio/pcm", pcm.sampleRate(), PCM_CHANNELS, PCM_BIT_DEPTH, null);
        } catch (Exception error) {
            closeQuietly(body);
            if (ProviderHttp.isUnexpected(error)) {
                log.warn(LogEvents.GEMINI_TTS_STREAM_FAILED + " context=synthesizeStream reason={}", error.toString());
            }
            throw ProviderHttp.asProviderFailure(
                    error, ProviderErrorCode.GEMINI_TTS_NETWORK_FAILED, "답변 음성 서버에 연결하지 못했어요.");
        }
    }

    private record Sent<T>(HttpResponse<T> response, String backend) {}

    /**
     * 이번 요청을 부를 순서. Vertex가 켜져 있으면 맨 앞이고, 그다음은 지금 키부터 돌아가며 모든 키다.
     */
    private int[] routes() {
        int offset = vertex.enabled() ? 1 : 0;
        int[] order = new int[offset + apiKeys.size()];
        if (offset == 1) {
            order[0] = VERTEX;
        }
        int firstKey = apiKeys.isEmpty() ? 0 : activeKey.get() % apiKeys.size();
        for (int i = 0; i < apiKeys.size(); i++) {
            order[offset + i] = (firstKey + i) % apiKeys.size();
        }
        return order;
    }

    /**
     * Vertex(켜져 있으면)부터 부르고, Vertex가 429·5xx·연결 실패면 키로 넘어간다. 키는 429일 때만 다음 키로 넘어간다.
     * 마지막으로 받은 응답을 돌려준다. 성공인지는 부른 쪽이 본다.
     */
    private <T> Sent<T> send(
            String context, SpeechInput input, String voice, RequestDeadline deadline, boolean stream,
            HttpResponse.BodyHandler<T> handler) throws IOException, InterruptedException {
        int[] routes = routes();
        int offset = vertex.enabled() ? 1 : 0;
        HttpResponse<T> response = null;
        for (int i = 0; i < routes.length; i++) {
            boolean last = i + 1 == routes.length;
            if (routes[i] == VERTEX) {
                try {
                    response = sendVertex(context, input, voice, deadline, stream, handler);
                } catch (IOException failure) {
                    // 토큰을 못 받았거나 Vertex에 연결이 안 됐다. 키가 남아 있으면 키로 부른다.
                    if (last) {
                        throw failure;
                    }
                    log.warn(LogEvents.GEMINI_TTS_VERTEX_FALLBACK + " context={} reason={}", context, failure.getClass().getSimpleName());
                    continue;
                }
                int status = response.statusCode();
                if (last || (status != 429 && status < 500)) {
                    return new Sent<>(response, "vertex");
                }
                ProviderHttp.logHttpFailure(log, LogEvents.GEMINI_HTTP_FAILED, context + " backend=vertex", status, failureBytes(response.body()));
                log.warn(LogEvents.GEMINI_TTS_VERTEX_FALLBACK + " context={} status={}", context, status);
                continue;
            }
            int key = routes[i];
            usageListener.onCall();
            String apiKey = apiKeys.get(key);
            response = httpClient.send(
                    stream ? buildStreamHttpRequest(input, voice, deadline, apiKey) : buildSpeechHttpRequest(input, voice, deadline, apiKey),
                    handler);
            if (response.statusCode() != 429) {
                break;
            }
            usageListener.onRateLimited();
            if (!switchKeyAfterRateLimit(context, key, i - offset)) {
                break;
            }
            if (response.body() instanceof InputStream discarded) {
                closeQuietly(discarded);
            }
        }
        return new Sent<>(response, "key");
    }

    private <T> HttpResponse<T> sendVertex(String context, SpeechInput input, String voice, RequestDeadline deadline,
                                         boolean stream, HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException {
        for (int attempt = 0; ; attempt++) {
            deadline.requireTimeRemaining();
            HttpResponse<T> response = httpClient.send(buildVertexRequest(input, voice, deadline, stream), handler);
            long delay = VertexRetryPolicy.delayMillis(response.statusCode(), response.headers(), attempt, deadline);
            if (delay < 0) {
                return response;
            }
            // 이전 SSE 연결을 닫은 뒤에만 재시도한다. 첫 오디오를 전달한 뒤에는 다시 시작하지 않는다.
            if (response.body() instanceof InputStream body) {
                closeQuietly(body);
            }
            log.warn("gemini-tts.vertex-retry context={} status={} attempt={} delay_ms={}",
                    context, response.statusCode(), attempt + 1, delay);
            Thread.sleep(delay);
        }
    }

    /** 실패 응답 본문 앞부분. 스트림이면 읽고 닫는다. */
    private static byte[] failureBytes(Object body) {
        if (body instanceof byte[] bytes) {
            return bytes;
        }
        if (body instanceof InputStream stream) {
            try (stream) {
                return stream.readNBytes(FAILURE_BODY_LOG_LIMIT * 4);
            } catch (IOException ignored) {
                return new byte[0];
            }
        }
        return new byte[0];
    }

    /**
     * Vertex AI 요청. 몸통은 스트리밍(키) 길과 같고 목소리 칸만 Vertex 문서 모양(voiceConfig.voice)이다.
     * stream이 아니면 generateContent로 WAV 한 덩어리를 받는다(decodeAudioData가 헤더를 벗긴다).
     */
    private HttpRequest buildVertexRequest(SpeechInput input, String voice, RequestDeadline deadline, boolean stream)
            throws IOException {
        deadline.requireTimeRemaining();
        ObjectNode body = contentsBody(input, voice, true);
        HttpRequest.Builder builder = HttpRequest.newBuilder(vertex.uri(ttsModel, stream))
                .header("authorization", "Bearer " + vertex.accessToken())
                .header("X-Vertex-AI-LLM-Request-Type", "shared")
                .header("content-type", "application/json");
        if (stream) {
            builder.header("accept", "text/event-stream");
        }
        return deadline.applyTo(builder.POST(HttpRequest.BodyPublishers.ofByteArray(
                        body.toString().getBytes(StandardCharsets.UTF_8))))
                .build();
    }

    /** Interactions API(synthesize)와 같은 모델·목소리·입력 문장 - 목소리 설정이 두 길에서 갈리지 않게 한다. */
    private HttpRequest buildStreamHttpRequest(SpeechInput input, String voice, RequestDeadline deadline, String apiKey) {
        ObjectNode body = contentsBody(input, voice, false);
        return deadline.applyTo(HttpRequest.newBuilder(URI.create(String.format(STREAM_URL_FORMAT, ttsModel)))
                        .header("x-goog-api-key", apiKey)
                        .header("content-type", "application/json")
                        .header("accept", "text/event-stream")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(
                                body.toString().getBytes(StandardCharsets.UTF_8))))
                .build();
    }

    /** contents/generationConfig 몸통. Vertex는 목소리를 voiceConfig.voice로, AI Studio는 prebuiltVoiceConfig.voiceName으로 받는다. */
    private ObjectNode contentsBody(SpeechInput input, String voice, boolean vertexVoice) {
        ObjectNode body = objectMapper.createObjectNode();
        ObjectNode content = body.putArray("contents").addObject();
        content.put("role", "user");
        ObjectNode part = content.putArray("parts").addObject();
        part.put("text", transcript(input));
        if (usesSpeechMetadata() && !input.style().isBlank()) {
            part.putObject("speechMetadata").put("style", input.style());
        }
        ObjectNode generationConfig = body.putObject("generationConfig");
        generationConfig.putArray("responseModalities").add("AUDIO");
        ObjectNode voiceConfig = generationConfig.putObject("speechConfig").putObject("voiceConfig");
        String voiceName = voice == null ? ttsVoice : voice;
        if (vertexVoice && usesSpeechMetadata()) {
            voiceConfig.put("voice", voiceName);
        } else {
            voiceConfig.putObject("prebuiltVoiceConfig").put("voiceName", voiceName);
        }
        return body;
    }

    /**
     * 429를 받은 key 다음 키가 남아 있으면 그 키로 바꾸고 true. 다음 요청도 바뀐 키로 시작한다.
     * 그래서 한 키의 하루 한도가 끝나면 다른 키를 쓰고, 그 키도 끝나면 (그사이 초기화된) 앞 키로 돌아온다.
     */
    private boolean switchKeyAfterRateLimit(String context, int key, int attempt) {
        if (attempt + 1 >= apiKeys.size()) {
            return false;
        }
        int next = (key + 1) % apiKeys.size();
        activeKey.compareAndSet(key, next);
        // 키 값은 남기지 않고 몇 번째 키인지만 남긴다.
        log.warn(LogEvents.GEMINI_TTS_KEY_SWITCHED + " context={} status=429 key_index={} next_key_index={}", context, key, next);
        return true;
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (Exception ignored) {
            // 이미 닫혔거나 연결이 끊겼다.
        }
    }

    private byte[] fetchPcm(String context, SpeechInput input, String voice, RequestDeadline deadline) {
        try {
            Sent<byte[]> sent = send(context, input, voice, deadline, false, HttpResponse.BodyHandlers.ofByteArray());
            HttpResponse<byte[]> response = sent.response();
            if (response.statusCode() / 100 != 2) {
                ProviderHttp.logHttpFailure(log, LogEvents.GEMINI_HTTP_FAILED, context, response.statusCode(), response.body());
                throw new ProviderException(
                        ProviderErrorCode.GEMINI_TTS_FAILED, "답변 음성을 만들지 못했어요.", response.statusCode() >= 429);
            }
            byte[] pcm = decodeAudioData(response.body());
            if (pcm.length == 0) {
                logEmptyAudio(context, response.statusCode(), response.body());
                throw new ProviderException(ProviderErrorCode.GEMINI_TTS_EMPTY, "답변 음성이 비어 있어요.");
            }
            // 호출 한 번마다 한 줄 - Grafana가 하루 사용량을 한도(무료 100회/일)와 비교한다. 문장은 남기지 않는다.
            log.info(LogEvents.GEMINI_TTS_OK + " context={} model={} chars={} audio_bytes={} backend={}",
                    context, ttsModel, input.text().length(), pcm.length, sent.backend());
            return pcm;
        } catch (Exception error) {
            throw ProviderHttp.asProviderFailure(error, ProviderErrorCode.GEMINI_TTS_NETWORK_FAILED, "답변 음성 서버에 연결하지 못했어요.");
        }
    }

    /**
     * 응답 JSON에서 raw PCM(base64)을 뽑는다 - 실제 응답 구조는
     * {"steps":[{"type":"model_output","content":[{"type":"audio","mime_type":"audio/l16; rate=24000; channels=1","data":"<base64>"}]}]} 다.
     * steps/content 둘 다 배열이라 첫 번째 항목만 보지 않고 data가 채워진 첫 항목을 찾는다.
     *
     * <p>3.8 모델은 WAV(RIFF 헤더 포함)를 주고 3.1 preview는 raw PCM을 준다. WAV면 헤더를 벗긴다.
     * 헤더를 소리로 이어 붙이면 앞에 잡음이 끼고 길이 계산이 틀어진다.
     *
     * <p>Vertex generateContent는 {"candidates":[{"content":{"parts":[{"inlineData":{"data":"<base64 WAV>"}}]}}]} 모양이다.
     */
    private byte[] decodeAudioData(byte[] responseBody) throws Exception {
        JsonNode payload = objectMapper.readTree(responseBody);
        if (payload.has("candidates")) {
            ByteArrayOutputStream audio = new ByteArrayOutputStream();
            for (JsonNode part : payload.path("candidates").path(0).path("content").path("parts")) {
                String base64 = part.path("inlineData").path("data").asText(null);
                if (base64 != null && !base64.isBlank()) {
                    audio.writeBytes(stripWavHeader(Base64.getDecoder().decode(base64)));
                }
            }
            return audio.toByteArray();
        }
        for (JsonNode step : payload.path("steps")) {
            for (JsonNode content : step.path("content")) {
                String base64 = content.path("data").asText(null);
                if (base64 != null && !base64.isBlank()) {
                    return stripWavHeader(Base64.getDecoder().decode(base64));
                }
            }
        }
        return new byte[0];
    }

    /** RIFF/WAVE면 data 청크의 PCM만 돌려준다. 아니면 그대로 둔다(이미 raw PCM). */
    static byte[] stripWavHeader(byte[] audio) {
        if (audio.length < 12 || !hasTag(audio, 0, "RIFF") || !hasTag(audio, 8, "WAVE")) {
            return audio;
        }
        int offset = 12;
        while (offset + 8 <= audio.length) {
            long size = (audio[offset + 4] & 0xffL) | (audio[offset + 5] & 0xffL) << 8
                    | (audio[offset + 6] & 0xffL) << 16 | (audio[offset + 7] & 0xffL) << 24;
            int start = offset + 8;
            if (hasTag(audio, offset, "data")) {
                // 스트리밍으로 만든 WAV는 크기 칸이 0이나 0xFFFFFFFF일 수 있다. 그러면 끝까지 읽는다.
                int end = size == 0 || start + size > audio.length ? audio.length : (int) (start + size);
                return Arrays.copyOfRange(audio, start, end);
            }
            if (start + size > audio.length) {
                break;
            }
            offset = (int) (start + size + (size & 1));
        }
        return audio;
    }

    private static boolean hasTag(byte[] bytes, int offset, String tag) {
        for (int i = 0; i < tag.length(); i++) {
            if (bytes[offset + i] != tag.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    // Only the explicitly supported older models use prompt-style TTS. Gemini 3.8 and newer
    // treat text as a verbatim transcript; directions belong in speech metadata.
    private boolean usesSpeechMetadata() {
        return !ttsModel.startsWith("gemini-2.5-") && !ttsModel.startsWith("gemini-3.1-");
    }

    private String transcript(SpeechInput input) {
        if (usesSpeechMetadata() || input.style().isBlank()) {
            return input.text();
        }
        return input.style() + "\n"
                + "Read the following Korean line aloud exactly as written, in natural Korean, and say nothing else:\n"
                + input.text();
    }

    private HttpRequest buildSpeechHttpRequest(SpeechInput input, String voice, RequestDeadline deadline, String apiKey) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", ttsModel);
        if (usesSpeechMetadata()) {
            ObjectNode turn = body.putArray("input").addObject().put("type", "user_input");
            ObjectNode content = turn.putArray("content").addObject()
                    .put("type", "text").put("text", input.text());
            if (!input.style().isBlank()) {
                content.putArray("annotations").addObject()
                        .put("type", "speech_metadata").put("style", input.style());
            }
        } else {
            body.put("input", transcript(input));
        }
        // mime_type은 넣지 않는다. 3.1 preview는 audio/l16을 400으로 거절한다(2026-11-21 실측).
        // 그래서 env로 3.1에 되돌려도 깨지지 않게, 3.8이 주는 WAV는 decodeAudioData()에서 헤더를 벗긴다.
        body.putObject("response_format").put("type", "audio");
        ObjectNode generationConfig = body.putObject("generation_config");
        generationConfig.putArray("speech_config").addObject().put("voice", voice == null ? ttsVoice : voice);
        return deadline.applyTo(HttpRequest.newBuilder(URI.create(BASE_URL))
                        .header("x-goog-api-key", apiKey)
                        .header("content-type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(
                                body.toString().getBytes(StandardCharsets.UTF_8))))
                .build();
    }

    /**
     * 200인데도 decodeAudioData()가 오디오를 못 찾았을 때 실제 응답 구조를 남긴다 - steps/content
     * 배열이 비어 있거나 예상 밖 형태로 바뀌는 경우를 대비한 안전망이다. 필드 이름/구조를 보는 게
     * 목적이라 FAILURE_BODY_LOG_LIMIT보다 넉넉하게 남긴다.
     */
    private void logEmptyAudio(String context, int statusCode, byte[] responseBody) {
        String bodySnippet = new String(responseBody, StandardCharsets.UTF_8);
        int limit = FAILURE_BODY_LOG_LIMIT * 4;
        if (bodySnippet.length() > limit) {
            bodySnippet = bodySnippet.substring(0, limit) + "...(truncated)";
        }
        log.warn(
                LogEvents.GEMINI_TTS_EMPTY_AUDIO + " context={} status={} responseBody={}",
                context, statusCode, bodySnippet);
    }

}
