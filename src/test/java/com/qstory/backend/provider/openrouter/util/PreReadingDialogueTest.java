package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.util.List;
import org.junit.jupiter.api.Test;

class PreReadingDialogueTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final OpenRouterClient client;

    PreReadingDialogueTest() {
        RoutePromptService prompts = mock(RoutePromptService.class);
        when(prompts.requireCompanionSafetyFragment(anyString())).thenReturn("위험한 행동은 막는다.");
        client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(),
                prompts, mock(AppProperties.class, RETURNS_DEEP_STUBS));
    }

    private OpenRouterClient.CompanionRequest request(DialogueInput input, String cover) {
        return new OpenRouterClient.CompanionRequest(
                "로봇이 대신 자 줄까?", "v1", "나 대신 좀 자 줘!", "SLEEP-SPK-NARRATOR",
                List.of("SLEEP-SPK-NARRATOR"), List.of("결말"), null, input, null, null,
                OpenRouterClient.AttemptPolicy.OFF, false, cover);
    }

    @Test
    void preReadingKeepsRealHistoryButDiscardsStorySceneAndActions() throws Exception {
        DialogueInput input = DialogueInput.fromBody(mapper.readTree("""
                {"activity":"PRE_READING","anchorId":"SLEEP-Q-A",
                 "scene":{"title":"나중 장면","visual":"상상한 바다"},
                 "executedActions":["이야기를 바꿈"],"help":{"step":1,"total":1,"hint":"정답"},
                 "history":[{"role":"CHARACTER","text":"표지를 보니 어떤 생각이 들어?"},
                            {"role":"CHILD","text":"로봇이 보여"}]}
                """));
        assertThat(input.preReading()).isTrue();
        assertThat(input.isInvite()).isFalse();
        assertThat(input.scene()).isNull();
        assertThat(input.help()).isNull();
        assertThat(input.executedActions()).isEmpty();
        JsonNode payload = client.companionUserPayload(request(input, null));
        assertThat(payload.path("bookTitle").asText()).isEqualTo("나 대신 좀 자 줘!");
        assertThat(payload.path("childMessage").asText()).isEqualTo("로봇이 대신 자 줄까?");
        assertThat(payload.path("conversationSoFar").get(1).path("text").asText()).isEqualTo("로봇이 보여");
        assertThat(payload.has("currentScene")).isFalse();
        assertThat(payload.has("questionInvite")).isFalse();
    }

    @Test
    void registeredCoverIsSentAsAnImageAlongsideActualChildMessage() throws Exception {
        DialogueInput input = DialogueInput.fromBody(mapper.readTree("{\"activity\":\"PRE_READING\"}"));
        JsonNode body = mapper.readTree(client.buildCompanionChatBody(request(input, "https://example.test/cover.webp"), false));
        JsonNode parts = body.path("messages").get(1).path("content");
        assertThat(parts.isArray()).isTrue();
        assertThat(parts.get(0).path("text").asText()).contains("로봇이 대신 자 줄까?");
        assertThat(parts.get(1).path("type").asText()).isEqualTo("image_url");
        assertThat(parts.get(1).path("image_url").path("url").asText()).isEqualTo("https://example.test/cover.webp");
        String prompt = body.path("messages").get(0).path("content").asText();
        assertThat(prompt).contains("'큐돌이'", "실제 표지 이미지", "구체적인 대상과 뜻에 먼저 답한다", "안전 규칙");
        assertThat(prompt).doesNotContain("이야기 세계 안의 인물로서 실제로 겪은 것처럼", "남매가 어떻게 하는지");
    }

    @Test
    void missingCoverIsExplicitAndOrdinaryDialogueKeepsTextOnlyFormat() throws Exception {
        DialogueInput input = DialogueInput.fromBody(mapper.readTree("{\"activity\":\"PRE_READING\"}"));
        JsonNode pre = mapper.readTree(client.buildCompanionChatBody(request(input, null), false));
        assertThat(pre.path("messages").get(1).path("content").isTextual()).isTrue();
        assertThat(client.companionUserPayload(request(input, null)).path("coverProvided").asBoolean()).isFalse();
        JsonNode normal = mapper.readTree(client.buildCompanionChatBody(request(DialogueInput.empty(), "https://example.test/cover.webp"), false));
        assertThat(normal.path("messages").get(1).path("content").isTextual()).isTrue();
    }
    @Test
    void relativeCoverPathIsNotSentBecauseOpenRouterRejectsTheWholeRequest() throws Exception {
        DialogueInput input = DialogueInput.fromBody(mapper.readTree("{\"activity\":\"PRE_READING\"}"));
        String relative = "/story/sleep-for-me/illustrations/sleep-cover-v2.webp";
        JsonNode body = mapper.readTree(client.buildCompanionChatBody(request(input, relative), false));
        assertThat(body.path("messages").get(1).path("content").isTextual()).isTrue();
        assertThat(client.companionUserPayload(request(input, relative)).path("coverProvided").asBoolean()).isFalse();
        assertThat(OpenRouterClient.isFetchableImageUrl(relative)).isFalse();
        assertThat(OpenRouterClient.isFetchableImageUrl("https://example.test/cover.webp")).isTrue();
    }

    @Test
    void allDialogueModesSendViolenceGuidanceAlongsideTheirExistingContext() throws Exception {
        for (String activity : List.of("", "PRE_READING", "ROBOT", "REPORTER", "AUTHOR")) {
            var input = DialogueInput.fromBody(mapper.createObjectNode().put("activity", activity));
            var body = mapper.readTree(client.buildCompanionChatBody(request(input, null), true));
            var prompt = body.path("messages").get(0).path("content").asText();
            assertThat(prompt).contains("상대도 아프거나 무서울 수", "다정한 표현이나 해치지 않는 행동", "억지 사과·칭찬·공감을 요구하거나")
                    .contains("거절·도움 요청·사건 질문은 맥락대로 답한다")
                    .doesNotContain("안전은 현실의 위험한 행동과 부적절한 내용에만");
        }
    }

}
