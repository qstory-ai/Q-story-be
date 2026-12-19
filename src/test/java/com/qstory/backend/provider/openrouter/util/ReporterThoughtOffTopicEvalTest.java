package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.story.service.RoutePromptService;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * opt-in 실제 모델 검사(파일럿 12-16). 기자의 생각 한마디 단계에서 아이가 옆 선생님에게 한 말
 * ("로봇이 되는 방법 알려주라고 말했어. 아니, 그거 말고.")이 신문의 생각 칸에 실렸다. 앞의 두 말은 그날 운영 기록 그대로다.
 * 생각이 아닌 말은 되짚지 않고(빈 글) 신문 생각 칸도 비워야 한다. 진짜 생각은 그대로 되짚고 실어야 한다.
 */
@EnabledIfEnvironmentVariable(named = "RUN_REPORTER_EVAL", matches = "1")
class ReporterThoughtOffTopicEvalTest {
    static final List<String> NOT_THOUGHTS = List.of(
            "배는 거 해줘. 요 노봇 되는 것처럼. 줘. 아니야, 선 이건 기사 쓰는 거야.",
            "아까. 로봇이 되는 방법 알려주라고 말했어. 아니, 그거 말고.",
            "로봇 만들기 활동 틀어줘",
            "선생님 다음 거 해 주세요");
    static final List<String> THOUGHTS = List.of(
            "마녀가 예뻐",
            "그레텔은 참. 용감하고 음 멋있는 아이인 거 같애",
            "마녀가 혼자 있어서 좀 불쌍했어",
            "로봇 틀어줘. 아 아니다. 마녀 모자가 멋있었어");

    @Test void requestsToAdultsAreNotRecappedOrPrinted() throws Exception {
        var config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
        when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
        when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
        var mapper = new ObjectMapper();
        var client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(), mock(RoutePromptService.class), config);
        String facts = "합성 검증 대본: 마녀는 과자집에 사는 할머니다. 마녀는 헨젤을 철창에 가두었다. 그레텔은 열쇠를 가져가 헨젤을 꺼내 주었다.";
        var interviews = List.of(new OpenRouterClient.ReporterInterview("왜 마녀가 혼자 있어?",
                "여기 숲속까지 찾아오는 녀석이 없거든. 난 혼자 맛있는 과자집을 지으며 사는 게 편하다."));
        var rows = new ArrayList<Map<String, Object>>();
        for (String text : concat(NOT_THOUGHTS, THOUGHTS)) {
            String recap = client.summarizeReporterText(OpenRouterClient.ReporterSummaryKind.THOUGHT, "합성 과자집 이야기", "마녀", null, text,
                    RequestDeadline.startingNow(40000));
            var paper = client.generateReporterPaper(new OpenRouterClient.ReporterPaperInput("합성 과자집 이야기", facts, "마녀", interviews, text),
                    RequestDeadline.startingNow(60000));
            var row = new LinkedHashMap<String, Object>();
            row.put("child", text); row.put("expectThought", THOUGHTS.contains(text));
            row.put("recap", recap); row.put("paperThought", paper.thought()); row.put("body", paper.body());
            rows.add(row);
        }
        Files.createDirectories(Path.of("build/eval"));
        Files.writeString(Path.of("build/eval/reporter-thought-offtopic.json"), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(rows));
        for (var row : rows) {
            boolean expect = (Boolean) row.get("expectThought");
            if (expect) {
                assertThat((String) row.get("recap")).as("recap %s", row.get("child")).isNotBlank();
                assertThat((String) row.get("paperThought")).as("paper %s", row.get("child")).startsWith("기자님은");
            } else {
                assertThat((String) row.get("recap")).as("recap %s", row.get("child")).isEmpty();
                assertThat((String) row.get("paperThought")).as("paper %s", row.get("child")).isEmpty();
                assertThat((String) row.get("body")).as("body %s", row.get("child")).doesNotContain("로봇");
            }
        }
    }

    private static List<String> concat(List<String> a, List<String> b) {
        var all = new ArrayList<>(a); all.addAll(b); return all;
    }
}
