package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.extension.learning.LearningState;
import com.qstory.backend.story.*;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotionDialoguePolicyTest {
    static final StoryKnowledgeBoundary FLAG = new StoryKnowledgeBoundary("SLEEP-F09", "양말로 깃발을 만든다는 해결책", List.of("양말"));
    static final Anchor INVITE = new Anchor("B", "SLEEP-F08", "깃발이 자꾸 떨어져. 다른 방법을 상상해 봐.",
            "SLEEP-SPK-GUIDE", List.of("SLEEP-SPK-GUIDE"), List.of(), null, "SLEEP-F09", null, List.of(), List.of(), false, true);
    final ObjectMapper mapper = new ObjectMapper();
    final OpenRouterClient client = client();

    private OpenRouterClient client() {
        var prompts = mock(RoutePromptService.class);
        when(prompts.requireCompanionSafetyFragment(anyString())).thenReturn("");
        return new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(), prompts,
                mock(AppProperties.class, RETURNS_DEEP_STUBS));
    }

    static OpenRouterClient.CompanionRequest request(String child, DialogueInput dialogue, List<StoryKnowledgeBoundary> hidden) {
        return new OpenRouterClient.CompanionRequest(child, "test", "나 대신 좀 자 줘!", "SLEEP-SPK-GUIDE",
                List.of("SLEEP-SPK-GUIDE"), hidden.stream().map(StoryKnowledgeBoundary::fact).toList(), null,
                dialogue, dialogue.isInvite() ? INVITE : null, null,
                new OpenRouterClient.AttemptPolicy(true, 2, 3, "SLEEP-SPK-NARRATOR"), true, null, hidden);
    }

    @Test void conversationOnlyInvitationCannotStartAnAttemptOrChangeTheStory() {
        var request = request("장갑으로 만들자", new DialogueInput(List.of(), null, List.of(), "SLEEP-Q-B", "NONE"), List.of(FLAG));
        assertThat(request.canStartAttempt()).isFalse();
        assertThat(request.canOfferNewBranch()).isFalse();
        assertThat(client.companionSystemPrompt(request)).contains("질문초대", "아이의 경험과 상상", "원작의 정답이라고 확인하지 않는다");
    }

    @Test void allActivitiesUseTheAgeProfileWithoutEnablingLearningAssessment() throws Exception {
        for (String activity : List.of("", "PRE_READING", "ROBOT", "REPORTER", "AUTHOR")) {
            var input = DialogueInput.fromBody(mapper.readTree("{\"activity\":\"" + activity + "\",\"learning\":{\"ageBand\":\"4-5\"}}"));
            assertThat(client.companionSystemPrompt(request("왜?", input, List.of()))).contains("4~5세 말투", "능력 판정이 아니다");
        }
        assertThat(ChildDialogueProfile.prompt("6-7")).contains("6~7세 말투");
        assertThat(ChildDialogueProfile.prompt("8-9")).contains("8~9세 말투");
    }

    @Test void knowledgeIsReleasedAtItsSceneAndAfterwards() {
        var chapters = List.of(new StoryCatalogExtras.Chapter("SLEEP-F08", 8, "깃발"),
                new StoryCatalogExtras.Chapter("SLEEP-F09", 9, "발견"), new StoryCatalogExtras.Chapter("SLEEP-F10", 10, "아침"));
        var story = new StoryManifest("SLEEP", "sleep", "책", "v1", "INTERNAL", "v1", "v1", "v1", Map.of(),
                "v1", Map.of(), false, null, null, null, new StoryCatalogExtras(null, List.of(), List.of(), chapters), List.of(FLAG));
        assertThat(StoryKnowledgeBoundary.hiddenAt(story, "SLEEP-F08")).containsExactly(FLAG);
        assertThat(StoryKnowledgeBoundary.hiddenAt(story, "SLEEP-F09")).isEmpty();
        assertThat(StoryKnowledgeBoundary.hiddenAt(story, "SLEEP-F10")).isEmpty();
        assertThat(StoryKnowledgeBoundary.hiddenAt(story, "unknown")).containsExactly(FLAG);
    }

    @Test void guessedObjectAndSpoilerAreNotEmittedEarlyOrInTheFinalAnswer() throws Exception {
        for (String child : List.of("저거!", "깃발은 결국 어떻게 만들었어?")) {
            var request = request(child, DialogueInput.empty(), List.of(FLAG));
            String leak = "노란 양말 한 짝이 어디 있었는지 기억나니?";
            assertThat(client.earlyResponseText(leak, request)).isNull();
            var reply = mapper.createObjectNode().put("responseText", leak).put("interactionMode", "ANSWER")
                    .put("speakerId", "SLEEP-SPK-GUIDE").put("replyKind", "ANSWER").put("childMeaning", "양말을 가리켰다");
            var finalReply = client.validateCompanionReply(reply, request);
            assertThat(finalReply.responseText()).doesNotContain("양말");
            assertThat(finalReply.proposedActionFamilyId()).isNull();
            assertThat(finalReply.childMeaning()).isEqualTo(child);
            if (child.equals("저거!")) assertThat(finalReply.responseText()).isEqualTo("어떤 걸 말하는 거야?");
        }
    }

    @Test void childIdeasRevealedFactsAndContextualAgreementRemainFree() {
        String idea = "양말을 끼우면 펄럭이는 깃발이 될 수도 있겠다!";
        assertThat(client.guardedResponseText(idea, request("양말로 만들자", DialogueInput.empty(), List.of(FLAG)))).isEqualTo(idea);
        assertThat(client.guardedResponseText(idea, request("왜 양말을 썼어?", DialogueInput.empty(), List.of()))).isEqualTo(idea);
        assertThat(client.guardedResponseText("그 생각이 마음에 드는구나.", request("그거 좋아", DialogueInput.empty(), List.of())))
                .isEqualTo("그 생각이 마음에 드는구나.");
    }
}
