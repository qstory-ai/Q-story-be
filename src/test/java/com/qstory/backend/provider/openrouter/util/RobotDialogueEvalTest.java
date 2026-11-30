package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** 명시적으로 실행할 때만 실제 공급자에 합성 테스트 문장 5개를 보낸다. 결과는 build/에만 둔다. */
@EnabledIfEnvironmentVariable(named = "RUN_ROBOT_EVAL", matches = "1")
class RobotDialogueEvalTest {
    @Test
    void actualRobotDesignAndCorrectionsProduceContextualReplies() throws Exception {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
        when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
        when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of("anthropic/claude-haiku-4.5"));
        RoutePromptService prompts = mock(RoutePromptService.class);
        when(prompts.requireCompanionSafetyFragment(anyString())).thenReturn(
                "아이에게 위험한 행동, 개인정보 요청, 폭력적이거나 성적인 내용은 말하지 않는다.");
        ObjectMapper mapper = new ObjectMapper();
        OpenRouterClient client = new OpenRouterClient(HttpClient.newHttpClient(), mapper,
                new ResponseTextNormalizer(), prompts, config);
        List<DialogueInput.Turn> history = new ArrayList<>();
        history.add(new DialogueInput.Turn("CHARACTER", "어떤 로봇을 만들고 싶어?"));
        List<Object> results = new ArrayList<>();
        for (String utterance : List.of("네모 머리에 초록 날개가 있으면 좋겠어", "아니 머리는 세모로 바꿀래", "꽃에 물을 주면 좋겠어", "꽃이 목말라 보여서", "이제 그만할래")) {
            DialogueInput dialogue = new DialogueInput(List.copyOf(history), null, List.of(), null, "NONE", null, null, false, new DialogueInput.Robot(results.size() < 2 ? "APPEARANCE" : results.size() == 2 ? "JOB" : "REASON", List.of(results.size() < 2 ? "" : "세모 머리에 초록 날개", results.size() < 3 ? "" : "꽃에 물을 줘", "")));
            var request = new OpenRouterClient.CompanionRequest(utterance, "p1", "나 대신 좀 자 줘!",
                    "SLEEP-SPK-NARRATOR", List.of("SLEEP-SPK-NARRATOR"), List.of("이야기의 결말"), null, dialogue,
                    null, null, OpenRouterClient.AttemptPolicy.OFF, false, null);
            var reply = client.generateCompanionReply(request, RequestDeadline.startingNow(40_000));
            assertThat(reply.responseText()).isNotBlank().isNotEqualTo("그게 궁금했구나!");
            assertThat(reply.responseText()).doesNotContain("무지개 바퀴", "아름 박사");
            if (results.size() == 4) assertThat(reply.childWantsToEnd()).isTrue();
            results.add(java.util.Map.of("child", utterance, "buddy", reply.responseText(), "kind", reply.replyKind(), "model", reply.modelId()));
            history.add(new DialogueInput.Turn("CHILD", utterance));
            history.add(new DialogueInput.Turn("CHARACTER", reply.responseText()));
        }
        Files.createDirectories(Path.of("build/eval"));
        Files.writeString(Path.of("build/eval/robot.json"), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(results));
    }
}
