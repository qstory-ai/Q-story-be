package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** opt-in 실제 모델 검사. 합성 대본이므로 운영 SLEEP 원문 품질 검수를 대신하지 않는다. */
@EnabledIfEnvironmentVariable(named = "RUN_REPORTER_EVAL", matches = "1")
class ReporterContextEvalTest {
    @Test void feelingsHypotheticalsFactsAndHintsStayInContext() throws Exception {
        var config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().apiKey()).thenReturn(System.getenv("OPENROUTER_API_KEY"));
        when(config.providers().openRouter().llmModel()).thenReturn(System.getenv("OPENROUTER_LLM_MODEL"));
        when(config.providers().openRouter().llmFallbackModels()).thenReturn(List.of());
        var mapper = new ObjectMapper();
        var client = new OpenRouterClient(HttpClient.newHttpClient(), mapper, new ResponseTextNormalizer(), mock(RoutePromptService.class), config);
        String facts = "합성 검증 대본: 단이는 로봇 두두에게 대신 잠을 자 달라고 부탁했다. 두두는 누워서 눈을 감아 보았지만 잠이 오지 않았다. 단이는 잠이 들었다. 두두는 조용히 단이 옆에서 기다렸다. 아빠가 방에 들어오거나 선물을 준 장면은 없다.";
        String angle = "단이 대신 잠자기에 도전했던 일";
        var dialogue = DialogueInput.fromBody(mapper.valueToTree(Map.of("activity", "REPORTER", "workshop", Map.of("topic", angle, "notes", List.of())))).withWorkshopFacts(facts);
        var results = new ArrayList<Object>();
        for (String question : List.of("단이가 잘 때 어떤 마음이 들었어?", "단이 대신 잠들 때 만약 아빠가 왔으면 어떻게 했을 거야?", "아빠한테 어떤 선물을 받았어?")) {
            var request = new OpenRouterClient.CompanionRequest(question, "eval", "합성 잠자기 이야기", "SLEEP-SPK-DUDU", List.of("SLEEP-SPK-DUDU"), List.of(), null, dialogue, null, null);
            var reply = client.generateCompanionReply(request, RequestDeadline.startingNow(40000));
            assertThat(reply.responseText()).isNotBlank();
            if (!question.contains("선물")) assertThat(reply.responseText()).doesNotContain("나오지 않았", "잘 몰라", "모르겠");
            results.add(Map.of("question", question, "answer", reply.responseText()));
        }
        var hints = client.generateReporterHints("합성 잠자기 이야기", facts, "두두", List.of(new OpenRouterClient.ReporterInterview("잠이 왔어?", "잠이 오지 않았어요.")), angle, RequestDeadline.startingNow(40000));
        assertThat(hints).hasSizeBetween(1, 2).allSatisfy(hint -> assertThat(hint).doesNotContain("양말", "깃발"));
        results.add(Map.of("hints", hints));
        Files.createDirectories(Path.of("build/eval"));
        Files.writeString(Path.of("build/eval/reporter-context.json"), mapper.writerWithDefaultPrettyPrinter().writeValueAsString(results));
    }
}
