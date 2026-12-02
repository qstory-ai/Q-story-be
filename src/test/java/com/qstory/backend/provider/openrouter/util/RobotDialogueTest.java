package com.qstory.backend.provider.openrouter.util;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.util.List;
import org.junit.jupiter.api.Test;

class RobotDialogueTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final OpenRouterClient client;
    RobotDialogueTest() {
        RoutePromptService prompts = mock(RoutePromptService.class);
        when(prompts.requireCompanionSafetyFragment(anyString())).thenReturn("위험한 행동은 막는다.");
        client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(), prompts, mock(AppProperties.class, RETURNS_DEEP_STUBS));
    }
    @Test void robotUsesActualNotesAndHistoryInsteadOfTheStoryPersona() throws Exception {
        var input = DialogueInput.fromBody(mapper.readTree("""
            {"activity":"ROBOT","robot":{"topic":"JOB","notes":["네모 머리","",""]},
             "history":[{"role":"CHILD","text":"초록 날개도 있어"}],
             "anchorId":"SLEEP-Q-A","scene":{"title":"다른 장면"},
             "help":{"step":1,"total":1,"hint":"이야기 힌트"},"executedActions":["문 열기"]}
            """));
        var request = new OpenRouterClient.CompanionRequest("꽃에 물을 줬으면 좋겠어", "p1", "나 대신 좀 자 줘!",
            "SLEEP-SPK-NARRATOR", List.of("SLEEP-SPK-NARRATOR"), List.of(), null, input, null, null,
            OpenRouterClient.AttemptPolicy.OFF, false, "https://example.test/cover.webp");
        var body = mapper.readTree(client.buildCompanionChatBody(request, false));
        var payload = client.companionUserPayload(request);
        assertThat(input.preReading()).isFalse(); assertThat(input.isInvite()).isFalse();
        assertThat(input.help()).isNull(); assertThat(input.scene()).isNull(); assertThat(input.executedActions()).isEmpty();
        assertThat(payload.path("activity").asText()).isEqualTo("ROBOT");
        assertThat(payload.path("designTopic").asText()).isEqualTo("JOB");
        assertThat(payload.path("designNotes").get(0).asText()).isEqualTo("네모 머리");
        assertThat(payload.path("childMessage").asText()).isEqualTo("꽃에 물을 줬으면 좋겠어");
        assertThat(payload.path("conversationSoFar").get(0).path("text").asText()).isEqualTo("초록 날개도 있어");
        assertThat(body.path("messages").get(1).path("content").isTextual()).isTrue();
        assertThat(body.path("messages").get(0).path("content").asText()).contains("'큐돌이'", "실제로 말하거나 쓴 내용", "이번에 고친 생각을 우선", "위험한 행동은 막는다");
    }
    @Test void notesAreBoundedAndNotUsedOutsideRobotMode() {
        var body = mapper.createObjectNode().put("activity", "ROBOT");
        body.putObject("robot").put("topic", "REASON").putArray("notes").add("한".repeat(1000)).add("").add("이유").add("추가");
        var robot = DialogueInput.fromBody(body).robot();
        assertThat(robot.notes()).hasSize(3); assertThat(robot.notes().get(0)).hasSize(722);
        assertThat(robot.notes().get(1)).isEmpty();
        body.put("activity", "PRE_READING"); assertThat(DialogueInput.fromBody(body).robot()).isNull();
    }
}
