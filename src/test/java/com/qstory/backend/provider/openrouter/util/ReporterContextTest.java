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

    /** QA 12-07: 인물이 인터뷰를 마무리하는 인사를 하면 힌트가 앞 대화를 되풀이하거나 엉뚱하게 나왔다. */
    @Test void closingAnswerIsSkippedSoHintsFollowTheLastRealAnswer() throws Exception {
        respond("{\"hints\":[\"장갑 깃발은 어떻게 만들었어?\", \"깃발을 보고 단이는 뭐라고 했어?\"]}");
        var client = client();
        var interviews = List.of(
                new OpenRouterClient.ReporterInterview("왜 밤새 안 잤어?", "단이한테 깃발을 만들어 주고 싶었거든."),
                new OpenRouterClient.ReporterInterview("깃발은 뭘로 만들었어?", "단이 장갑이랑 빨래집게로 만들었어!"),
                new OpenRouterClient.ReporterInterview("고마워!", "나도 인터뷰 즐거웠어. 멋진 기사 기대할게, 안녕!"));
        assertThat(client.generateReporterHints("나 대신 좀 자 줘!", "대본", "두두", interviews, "깃발 만들기",
                RequestDeadline.startingNow(5000))).hasSize(2);
        var body = mapper.readTree(requestBody(requests.getValue()));
        var payload = mapper.readTree(body.at("/messages/1/content").asText());
        assertThat(payload.at("/followFrom/answer").asText()).isEqualTo("단이 장갑이랑 빨래집게로 만들었어!");
        assertThat(payload.path("latestAnswerIsClosing").asBoolean()).isTrue();
        assertThat(body.at("/messages/0/content").asText()).contains("followFrom").contains("latestAnswerIsClosing")
                .contains("대화와 상관없는 새 질문");
        assertThat(OpenRouterClient.REPORTER_HINT_VERSION).isEqualTo("REPORTER_HINT_V5");
    }

    @Test void ordinaryLastAnswerIsTheOneToFollow() throws Exception {
        respond("{\"hints\":[\"빨래집게는 어디서 찾았어?\"]}");
        var client = client();
        client.generateReporterHints("책", "대본", "두두", List.of(
                new OpenRouterClient.ReporterInterview("깃발은 뭘로 만들었어?", "단이 장갑이랑 빨래집게로 만들었어!")), "깃발",
                RequestDeadline.startingNow(5000));
        var payload = mapper.readTree(mapper.readTree(requestBody(requests.getValue())).at("/messages/1/content").asText());
        assertThat(payload.at("/followFrom/question").asText()).isEqualTo("깃발은 뭘로 만들었어?");
        assertThat(payload.path("latestAnswerIsClosing").asBoolean()).isFalse();
        assertThat(OpenRouterClient.reporterFollowFrom(List.of())).isNull();
    }

    @Test void hintsThatOnlyRewordAnAskedQuestionAreDropped() throws Exception {
        respond("{\"hints\":[\"왜 깃발을 만들었니?\", \"깃발을 단 배는 어디로 갔어?\"]}");
        assertThat(client().generateReporterHints("책", "대본", "두두",
                List.of(new OpenRouterClient.ReporterInterview("왜 깃발을 만들었어?", "단이를 기쁘게 해 주고 싶었어.")), "깃발",
                RequestDeadline.startingNow(5000))).containsExactly("깃발을 단 배는 어디로 갔어?");
        assertThat(OpenRouterClient.reporterNearSame("단이는뭐라고했어", "아빠는뭐라고했어")).isFalse();
        assertThat(OpenRouterClient.reporterClosing("단이 장갑이랑 빨래집게로 만들었어!")).isFalse();
        assertThat(OpenRouterClient.reporterClosing("오늘 인터뷰 정말 고마워!")).isTrue();
    }

    /** QA 12-15: 세 번 물은 뒤 둘째 힌트가 앞서 한 질문과 같은 장면·같은 마음을 다시 물었고, "만드려고" 오타가 나왔다. */
    @Test void hintsAskingTheSameFeelingAgainAreDroppedAndTyposFixed() throws Exception {
        respond("{\"hints\":[\"단이가 잠든 모습을 보고 어떤 생각이 들었어?\", \"깃발을 왜 만드려고 했어?\"]}");
        assertThat(client().generateReporterHints("책", "대본", "두두", List.of(
                        new OpenRouterClient.ReporterInterview("왜 밤새 안 잤어?", "단이를 지켜 주고 싶었어."),
                        new OpenRouterClient.ReporterInterview("잠든 단이를 보고 어떤 마음이 들었어?", "포근하고 좋았어."),
                        new OpenRouterClient.ReporterInterview("그다음엔 뭐 했어?", "깃발을 찾으러 갔어.")), "깃발",
                RequestDeadline.startingNow(5000))).containsExactly("깃발을 왜 만들려고 했어?");
        assertThat(OpenRouterClient.reporterAlreadyAsked("단이가 잠든 걸 봤을 때 어떤 생각이 들었어?", "단이가 잠든 모습을 봤을 때 기분이 어땠어?")).isTrue();
        // 다른 장면의 마음, 마음이 아닌 질문은 그대로 둔다.
        assertThat(OpenRouterClient.reporterAlreadyAsked("잠든 단이를 보고 어떤 마음이 들었어?", "깃발을 만들 때 어떤 마음이었어?")).isFalse();
        assertThat(OpenRouterClient.reporterAlreadyAsked("깃발은 뭘로 만들었어?", "장갑 깃발은 어떻게 만들었어?")).isFalse();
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
