package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import com.qstory.backend.common.util.RequestDeadline;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;

class ActivityQuestionRetryTest {
    final HttpClient http = mock(HttpClient.class);
    final ObjectMapper json = new ObjectMapper();
    OpenRouterClient client() {
        var config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn("test");
        when(config.providers().openRouter().llmModel()).thenReturn("test-model");
        when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
        return new OpenRouterClient(http, json, mock(ResponseTextNormalizer.class), mock(RoutePromptService.class), config);
    }
    OpenRouterClient.ActivityQuestionInput input() {
        return new OpenRouterClient.ActivityQuestionInput("PRE_READING", "나 대신 좀 자 줘!", null, "", "", List.of(), List.of(), "one", "UNKNOWN",
                List.of("깃발을 무엇으로 만들까?"));
    }
    HttpResponse<byte[]> response(String content) throws Exception {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(json.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", content))))).getBytes(StandardCharsets.UTF_8));
        return response;
    }
    @Test void retriesObservedOverlapOnceThenReturnsReviewedQuestion() throws Exception {
        var rejected = response("{\"question\":\"기둥에 무엇을 달아 보고 싶어?\"}");
        var accepted = response("{\"question\":\"표지를 보니 어떤 기분이 들어?\"}");
        var review = response("{\"overlap\":false}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(rejected, accepted, review);
        assertThat(client().generateActivityQuestion(input(), RequestDeadline.startingNow(30000))).isEqualTo("표지를 보니 어떤 기분이 들어?");
        verify(http, times(3)).send(any(), any());
    }
    @Test void neverLoopsOrReturnsTheRejectedQuestionAfterTwoCandidates() throws Exception {
        var rejected = response("{\"question\":\"어떤 깃발을 만들고 싶어?\"}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(rejected);
        assertThatThrownBy(() -> client().generateActivityQuestion(input(), RequestDeadline.startingNow(30000))).isInstanceOf(RuntimeException.class);
        verify(http, times(2)).send(any(), any());
    }

    @Test void reporterHintsUseTheChosenAngleAndAnswersAndDropRepeatedQuestions() throws Exception {
        var generated = response("{\"hints\":[\"배를 왜 만들었어?\",\"누구와 함께 타고 싶어?\",\"어디로 가고 싶어?\"]}");
        var review = response("{\"overlap\":false}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(generated, review);
        var hints = client().generateReporterHints("나 대신 좀 자 줘!", "상자 배를 만들었다", "단이",
                List.of(new OpenRouterClient.ReporterInterview("배를 왜 만들었어?", "두두와 모험을 떠나고 싶어서")),
                "상자 배 모험", RequestDeadline.startingNow(30000));
        assertThat(hints).containsExactly("누구와 함께 타고 싶어?", "어디로 가고 싶어?");
        var requests = org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
        verify(http, times(3)).send(requests.capture(), any());
        var bytes = new java.io.ByteArrayOutputStream();
        var complete = new java.util.concurrent.CompletableFuture<Void>();
        requests.getAllValues().getFirst().bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<java.nio.ByteBuffer>() {
            public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            public void onNext(java.nio.ByteBuffer buffer) { byte[] chunk = new byte[buffer.remaining()]; buffer.get(chunk); bytes.writeBytes(chunk); }
            public void onError(Throwable error) { complete.completeExceptionally(error); }
            public void onComplete() { complete.complete(null); }
        });
        complete.get(1, java.util.concurrent.TimeUnit.SECONDS);
        var payload = json.readTree(json.readTree(bytes.toString(StandardCharsets.UTF_8)).path("messages").get(1).path("content").asText());
        assertThat(payload.path("selectedAngle").asText()).isEqualTo("상자 배 모험");
        assertThat(payload.path("interviews").get(0).path("answer").asText()).isEqualTo("두두와 모험을 떠나고 싶어서");
    }
}
