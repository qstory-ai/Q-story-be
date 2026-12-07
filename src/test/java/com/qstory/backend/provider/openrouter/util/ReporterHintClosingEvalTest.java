package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.realtimeimage.service.RealtimeImagePrompts;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * QA 12-07 opt-in 실제 모델 검사(글만, 그림 생성 없음).
 * 기자단: 인물이 마무리 인사를 한 뒤에도 힌트가 앞 대화에 이어지는지. 로봇: 아이언맨을 말해도 그림 프롬프트에 이름·갑옷 낱말이 남지 않는지.
 * 결과는 build/eval/qa-1207.json에 남긴다. 합성 대본이라 운영 원문 검수를 대신하지 않는다.
 */
@EnabledIfEnvironmentVariable(named = "RUN_REPORTER_EVAL", matches = "1")
class ReporterHintClosingEvalTest {
    @Test void hintsFollowTheConversationAfterAClosingAnswerAndRobotPromptsStayOriginal() throws Exception {
        var config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
        when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
        when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
        var mapper = new ObjectMapper();
        var client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(), mock(RoutePromptService.class), config);
        String facts = "합성 검증 대본: 단이는 곰돌이를 구하러 가고 싶어 로봇 두두에게 대신 잠을 자 달라고 부탁했다. "
                + "두두는 잠이 오지 않아 밤새 단이 장갑으로 깃발을 만들었다. 아침에 단이는 깃발을 단 배를 보고 기뻐했다.";
        var interviews = List.of(
                new OpenRouterClient.ReporterInterview("왜 밤새 안 잤어?", "잠이 안 와서 단이한테 줄 깃발을 만들었어."),
                new OpenRouterClient.ReporterInterview("깃발은 뭘로 만들었어?", "단이 장갑이랑 빨래집게로 만들었어! 바람에 펄럭이게 높이 달았지."),
                new OpenRouterClient.ReporterInterview("그렇구나 고마워!", "나도 인터뷰 즐거웠어. 멋진 기사 기대할게, 안녕!"));
        var results = new ArrayList<Object>();
        for (int round = 0; round < 3; round++) {
            var hints = client.generateReporterHints("합성 잠자기 이야기", facts, "두두", interviews, "밤새 깃발을 만든 일",
                    RequestDeadline.startingNow(40000));
            assertThat(hints).hasSizeBetween(1, 2).allSatisfy(hint -> {
                assertThat(hint).doesNotContain("인터뷰", "기사");
                interviews.forEach(turn -> assertThat(hint).isNotEqualTo(turn.question()));
            });
            results.add(Map.of("round", round, "hints", hints));
        }
        String scene = client.generateActivityImagePrompt("ROBOT", "합성 잠자기 이야기",
                List.of("아이언맨처럼 생긴 로봇이야", "빨간색이랑 금색이고 하늘을 날아", "잃어버린 곰돌이를 찾아 줘"), RequestDeadline.startingNow(40000));
        String prompt = RealtimeImagePrompts.robotPrompt(scene);
        String childPart = prompt.substring(prompt.indexOf("CHILD'S ROBOT:"));
        assertThat(childPart).doesNotContainIgnoringCase("iron man").doesNotContain("아이언맨")
                .doesNotContainIgnoringCase("arc reactor").doesNotContainIgnoringCase("faceplate").doesNotContainIgnoringCase("armor");
        results.add(Map.of("robotScene", scene, "robotChildPart", childPart));
        Files.createDirectories(Path.of("build/eval"));
        Files.writeString(Path.of("build/eval/qa-1207.json"), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(results));
    }
}
