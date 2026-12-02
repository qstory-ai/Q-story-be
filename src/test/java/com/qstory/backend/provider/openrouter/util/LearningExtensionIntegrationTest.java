package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.extension.learning.LearningFeedback;
import com.qstory.backend.extension.learning.LearningState;
import com.qstory.backend.extension.learning.StoryPalAddon;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class LearningExtensionIntegrationTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final OpenRouterClient client;

    LearningExtensionIntegrationTest() {
        RoutePromptService prompts = mock(RoutePromptService.class);
        when(prompts.requireCompanionSafetyFragment(anyString())).thenReturn("안전 규칙");
        client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(),
                prompts, mock(AppProperties.class, RETURNS_DEEP_STUBS));
    }

    @AfterEach void reset() { System.clearProperty("QSTORY_STORYPAL_ENABLED"); }

    private OpenRouterClient.CompanionRequest request(DialogueInput dialogue) {
        return new OpenRouterClient.CompanionRequest("왜 그럴까?", "v1", "나 대신 좀 자 줘!", "SLEEP-SPK-NARRATOR",
                List.of("SLEEP-SPK-NARRATOR"), List.of(), null, dialogue, null, null,
                OpenRouterClient.AttemptPolicy.OFF, false, null);
    }

    @Test void disabledKeepsTheCurrentCompanionContract() throws Exception {
        System.setProperty("QSTORY_STORYPAL_ENABLED", "false");
        var req = request(DialogueInput.empty());
        var body = mapper.readTree(client.buildCompanionChatBody(req, false));
        assertThat(body.at("/response_format/json_schema/schema/properties").has("learningFeedback")).isFalse();
        assertThat(client.companionUserPayload(req).has("learningContext")).isFalse();
        assertThat(client.companionSystemPrompt(req)).doesNotContain(StoryPalAddon.VERSION);
    }

    @Test void enabledAddsMatchingPromptSchemaAndContextForStoryDialogue() throws Exception {
        System.setProperty("QSTORY_STORYPAL_ENABLED", "true");
        var req = request(DialogueInput.empty().withLearning(LearningState.initial("7-9")));
        var body = mapper.readTree(client.buildCompanionChatBody(req, true));
        assertThat(body.at("/response_format/json_schema/schema/properties").has("learningFeedback")).isTrue();
        assertThat(client.companionUserPayload(req).at("/learningContext/ageBand").asText()).isEqualTo("7-9");
        assertThat(client.companionSystemPrompt(req)).contains(StoryPalAddon.VERSION);
    }

    @Test void optInStoryLearningDoesNotChangePreOrPostReadingActivities() throws Exception {
        System.setProperty("QSTORY_STORYPAL_ENABLED", "true");
        for (String activity : List.of("PRE_READING", "ROBOT", "REPORTER", "AUTHOR")) {
            var dialogue = DialogueInput.fromBody(mapper.createObjectNode().put("activity", activity));
            var req = request(dialogue);
            var body = mapper.readTree(client.buildCompanionChatBody(req, false));
            assertThat(dialogue.activity()).isEqualTo(activity);
            assertThat(body.at("/response_format/json_schema/schema/properties").has("learningFeedback")).isFalse();
            assertThat(client.companionUserPayload(req).has("learningContext")).isFalse();
            assertThat(client.companionSystemPrompt(req)).doesNotContain(StoryPalAddon.VERSION);
        }
    }

    @Test void modelAttributionKeepsLearningFeedback() {
        var feedback = new LearningFeedback("CHILD_QUESTION", "NONE", false);
        var reply = new OpenRouterClient.CompanionReply("ANSWER", "그럴 수 있어.", "SLEEP-SPK-NARRATOR",
                null, null, null, "ANSWER", false, "", false, null, List.of(), null, null, feedback);
        var attributed = reply.withModelId("provider/actual-model");
        assertThat(attributed.modelId()).isEqualTo("provider/actual-model");
        assertThat(attributed.learningFeedback()).isEqualTo(feedback);
        assertThat(attributed.responseText()).isEqualTo(reply.responseText());
    }

    @Test void enrichingWorkshopFactsKeepsActivityNotesAndLearningState() throws Exception {
        var state = LearningState.initial("7-9");
        var input = DialogueInput.fromBody(mapper.readTree("""
                {"activity":"REPORTER","workshop":{"topic":"인물 인터뷰","notes":["로봇이 궁금해"]}}
                """)).withLearning(state).withWorkshopFacts("등록된 책의 사실");
        assertThat(input.activity()).isEqualTo("REPORTER");
        assertThat(input.workshop().notes()).containsExactly("로봇이 궁금해");
        assertThat(input.workshop().storyFacts()).isEqualTo("등록된 책의 사실");
        assertThat(input.learning()).isEqualTo(state);
    }
}
