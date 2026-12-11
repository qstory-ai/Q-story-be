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
                List.of("종이 깃발이 자꾸 떨어지네. 너라면 어떻게 해 보고 싶어?"));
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

    @Test void stackedModifierTriggersOneRegenerationWithoutReview() throws Exception {
        var awkward = response("{\"question\":\"어떤 맛 맛있는 과자를 먼저 먹어 보고 싶어?\"}");
        var tidy = response("{\"question\":\"어떤 맛 과자를 먼저 먹어 보고 싶어?\"}");
        var review = response("{\"overlap\":false}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(awkward, tidy, review);
        assertThat(client().generateActivityQuestion(input(), RequestDeadline.startingNow(30000))).isEqualTo("어떤 맛 과자를 먼저 먹어 보고 싶어?");
        verify(http, times(3)).send(any(), any());
    }
    @Test void semanticOverlapTriggersOneRegeneration() throws Exception {
        var responses = List.of(
                response("{\"question\":\"너도 잠들기 싫었던 적 있어?\"}"), response("{\"overlap\":true}"),
                response("{\"question\":\"배는 어떤 색으로 보이니?\"}"), response("{\"overlap\":false}"));
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(responses.get(0),responses.get(1),responses.get(2),responses.get(3));
        assertThat(client().generateActivityQuestion(input(), RequestDeadline.startingNow(30000))).isEqualTo("배는 어떤 색으로 보이니?");
        verify(http, times(4)).send(any(), any());
    }
    @Test void malformedReviewDoesNotExposeUncheckedQuestion() throws Exception {
        var candidate=response("{\"question\":\"깃발은 어떤 색이니?\"}");
        var review=response("{\"overlap\":\"false\"}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(candidate,review);
        assertThatThrownBy(() -> client().generateActivityQuestion(input(), RequestDeadline.startingNow(30000))).isInstanceOf(RuntimeException.class);
        verify(http, times(2)).send(any(), any());
    }
    @Test void otherActivitiesRetainSingleGenerationAndNoSemanticReview() throws Exception {
        var generated=response("{\"question\":\"어떤 로봇을 만들고 싶어?\"}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(generated);
        var robot = new OpenRouterClient.ActivityQuestionInput("ROBOT", "책", null, "", "APPEARANCE", List.of(), List.of(), "x");
        assertThat(client().generateActivityQuestion(robot, RequestDeadline.startingNow(30000))).isEqualTo("어떤 로봇을 만들고 싶어?");
        verify(http, times(1)).send(any(), any());
    }
    @Test void expiredSharedBudgetStopsBeforeAnotherProviderCall() throws Exception {
        var client=client();
        var rejected=response("{\"question\":\"어떤 깃발을 만들고 싶어?\"}");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(invocation -> {
            Thread.sleep(600);
            return rejected;
        });
        assertThatThrownBy(() -> client.generateActivityQuestion(input(), RequestDeadline.startingNow(500))).isInstanceOf(RuntimeException.class);
        verify(http, times(1)).send(any(), any());
    }
}
