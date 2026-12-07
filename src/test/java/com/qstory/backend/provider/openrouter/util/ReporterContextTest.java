package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ReporterContextTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient http = mock(HttpClient.class);
    private final ArgumentCaptor<HttpRequest> requests = ArgumentCaptor.forClass(HttpRequest.class);

    private OpenRouterClient client() {
        var config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn("test-key");
        when(config.providers().openRouter().llmModel()).thenReturn("test-model");
        var prompts = mock(RoutePromptService.class);
        when(prompts.requireCompanionSafetyFragment(anyString())).thenReturn("안전 규칙");
        return new OpenRouterClient(http, mapper, new ResponseTextNormalizer(), prompts, config);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void respond(String hints) throws Exception {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        var body = mapper.createObjectNode();
        body.putArray("choices").addObject().putObject("message").put("content", hints);
        when(response.body()).thenReturn(mapper.writeValueAsBytes(body));
        when(http.send(requests.capture(), any(HttpResponse.BodyHandler.class))).thenReturn((HttpResponse) response);
    }

    @Test void hintsSendTopicAndAnswersAndDiscardRepeatedQuestions() throws Exception {
        respond("""
                {"hints":["잠 을 잘 수 있었어!", "그때 어떤 마음이었어?", "그때 어떤 마음이었어!", "누구에게 도움을 청하고 싶었어?"]}
                """);
        var client = client();
        assertThat(client.generateReporterHints("나 대신 좀 자 줘!", "등록된 대본", "두두",
                List.of(new OpenRouterClient.ReporterInterview("잠을 잘 수 있었어?", "잠이 오지 않았어요.")),
                "단이 대신 잠자기", RequestDeadline.startingNow(5000)))
                .containsExactly("그때 어떤 마음이었어?", "누구에게 도움을 청하고 싶었어?");
        var body = mapper.readTree(requestBody(requests.getValue()));
        var payload = mapper.readTree(body.at("/messages/1/content").asText());
        assertThat(payload.path("selectedAngle").asText()).isEqualTo("단이 대신 잠자기");
        assertThat(payload.path("registeredStoryFacts").asText()).isEqualTo("등록된 대본");
        assertThat(payload.at("/recentInterviews/0/answer").asText()).isEqualTo("잠이 오지 않았어요.");
        assertThat(payload.at("/alreadyAsked/0").asText()).isEqualTo("잠을 잘 수 있었어?");
    }

    @Test void legacyRequestsHaveAnEmptyAngleAndStillUseTheConversation() throws Exception {
        respond("{\"hints\":[\"그때 어떤 마음이었어?\"]}");
        client().generateReporterHints("책", "대본", "두두", List.of(), null, RequestDeadline.startingNow(5000));
        var body = mapper.readTree(requestBody(requests.getValue()));
        assertThat(mapper.readTree(body.at("/messages/1/content").asText()).path("selectedAngle").asText()).isEmpty();
    }

    @Test void allRepeatedHintsFailWithoutReturningAnUnrelatedFallback() throws Exception {
        respond("{\"hints\":[\"왜 잠을 안 자!\"]}");
        assertThatThrownBy(() -> client().generateReporterHints("책", "대본", "두두",
                List.of(new OpenRouterClient.ReporterInterview("왜 잠을 안 자?", "잠이 안 와요.")), "잠자기", RequestDeadline.startingNow(5000)))
                .isInstanceOf(RuntimeException.class);
    }

    @Test void interviewPayloadKeepsTheActualQuestionAndPromptSeparatesHypotheticalsFromFacts() throws Exception {
        var dialogue = DialogueInput.fromBody(mapper.readTree("""
                {"activity":"REPORTER","workshop":{"topic":"두두 인터뷰 · 취재 방향: 단이 대신 잠자기","notes":[]}}
                """)).withWorkshopFacts("두두는 단이 대신 자 보려고 했다.");
        var req = new OpenRouterClient.CompanionRequest("만약 아빠가 왔으면 어떻게 했을 거야?", "p1", "나 대신 좀 자 줘!",
                "SLEEP-SPK-DUDU", List.of("SLEEP-SPK-DUDU"), List.of(), null, dialogue, null, null);
        var client = client();
        var payload = client.companionUserPayload(req);
        assertThat(payload.path("workshopTopic").asText()).contains("단이 대신 잠자기");
        assertThat(payload.path("childMessage").asText()).isEqualTo(req.transcript());
        assertThat(client.companionSystemPrompt(req)).contains("가정인지 먼저 구분", "가능한 해석임을 드러낸다", "조건을 유지", "실제로 일어났다고 말하지 않는다",
                        "바로 앞에 네가 말한 행동", "다른 장면의 행동으로 바꿔 답하지 않는다")
                .doesNotContain("대본에 없는 이유나 사건은 지어내지 말고 '그건 이야기에서 나오지 않았어'라고 솔직히 말한다.");
    }

    private static String requestBody(HttpRequest request) {
        var bytes = new java.io.ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            public void onNext(ByteBuffer item) { byte[] chunk = new byte[item.remaining()]; item.get(chunk); bytes.writeBytes(chunk); }
            public void onError(Throwable error) { throw new AssertionError(error); }
            public void onComplete() {}
        });
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
