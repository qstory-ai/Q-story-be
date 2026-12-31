package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** 모든 chat/completions 응답이 지나는 readChatPayload에서 한국어 문장 속 외국어 단어를 지운다. */
class OpenRouterChatPayloadCleanupTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private OpenRouterClient client() {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn("key");
        when(config.providers().openRouter().llmModel()).thenReturn("google/gemini-3.6-flash");
        RoutePromptService prompts = mock(RoutePromptService.class);
        when(prompts.requireCompanionSafetyFragment(anyString())).thenReturn("안전 규칙");
        return new OpenRouterClient(mock(HttpClient.class), objectMapper, new ResponseTextNormalizer(), prompts, config);
    }

    private String content(String inner) throws Exception {
        String body = objectMapper.writeValueAsString(objectMapper.createObjectNode().set("choices",
                objectMapper.createArrayNode().add(objectMapper.createObjectNode().set("message",
                        objectMapper.createObjectNode().put("role", "assistant").put("content", inner)))));
        JsonNode payload = client().readChatPayload(body.getBytes(StandardCharsets.UTF_8));
        return payload.path("choices").path(0).path("message").path("content").asText();
    }

    @Test
    void cleansEveryKoreanStringInsideJsonAnswer() throws Exception {
        String json = "{\"reply\":\"무지개집이라니 davvero 멋지다!\",\"nextQuestion\":\"깃발엔 뭘 그릴까?\","
                + "\"imagePrompt\":\"A rainbow house with a flag\",\"choices\":[\"정말 davvero 좋아\",\"TV 보기\"],\"score\":3}";
        JsonNode cleaned = objectMapper.readTree(content(json));
        assertThat(cleaned.path("reply").asText()).isEqualTo("무지개집이라니 멋지다!");
        assertThat(cleaned.path("nextQuestion").asText()).isEqualTo("깃발엔 뭘 그릴까?");
        assertThat(cleaned.path("imagePrompt").asText()).isEqualTo("A rainbow house with a flag");
        assertThat(cleaned.path("choices").path(0).asText()).isEqualTo("정말 좋아");
        assertThat(cleaned.path("choices").path(1).asText()).isEqualTo("TV 보기");
        assertThat(cleaned.path("score").asInt()).isEqualTo(3);
    }

    @Test
    void cleansPlainTextAnswerAndLeavesUntouchedAnswersAsIs() throws Exception {
        assertThat(content("우와 davvero 멋진 깃발이 되겠다!")).isEqualTo("우와 멋진 깃발이 되겠다!");
        String untouched = "{\"title\": \"하늘을 나는 집\"}";
        assertThat(content(untouched)).isEqualTo(untouched);
    }
}
