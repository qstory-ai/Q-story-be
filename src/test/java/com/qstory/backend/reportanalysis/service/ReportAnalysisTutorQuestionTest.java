package com.qstory.backend.reportanalysis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.storyreport.SessionKind;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 선생님 개별 회차(키오스크)도 아이 질문을 분류해 "기록된 질문"이 세어진다. 반 회차는 돌리지 않는다(UT 준비 12-29). */
class ReportAnalysisTutorQuestionTest {

    private static final String MODEL = "google/gemini-3.6-flash";
    private static final String CLASSIFIED = "{\"items\":[{\"turnId\":\"t2\",\"kind\":\"QUESTION\",\"level\":2,"
            + "\"category\":\"FACT_CAUSE\",\"followUp\":false,\"topic\":\"먹을 것이 모자란 까닭\",\"reason\":\"왜를 묻는 질문\"}]}";
    private static final String COMMON = "{\"scenes\":[]}";

    private final ObjectMapper json = new ObjectMapper();
    private final OpenRouterClient client = mock(OpenRouterClient.class);

    private ReportAnalysisService service() throws Exception {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().llmModel()).thenReturn(MODEL);
        answer("report_classify", CLASSIFIED);
        answer("q39_common", COMMON);
        return new ReportAnalysisService(client, json, config);
    }

    private void answer(String name, String body) throws Exception {
        when(client.structuredCompletion(
                anyString(), anyString(), any(), anyString(), any(), eq(name), anyInt(), anyDouble(),
                any(), anyString(), any()))
                .thenReturn(new OpenRouterClient.StructuredCompletion(json.readTree(body), MODEL));
    }

    private ReportAnalysisService.Input input(SessionKind kind) throws Exception {
        JsonNode content = json.readTree("{\"generatedContent\":{\"scenes\":[{\"id\":\"S1\",\"title\":\"숲속 집\"}]},"
                + "\"packageData\":{\"story\":{\"title\":\"헨젤과 그레텔\"},"
                + "\"routeContext\":{\"anchors\":{\"A1\":{\"sceneId\":\"S1\"}}}}}");
        return new ReportAnalysisService.Input(kind,
                List.of(Map.of("seq", 1, "role", "SYSTEM", "sceneId", "S1", "event", "READ"),
                        Map.of("seq", 2, "role", "CHILD", "sceneId", "S1", "text", "왜 먹을 게 모자랐어요?")),
                content, null, null, null, null, null, null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void tutorSessionClassifiesQuestionsWithoutPersonalLines() throws Exception {
        Map<String, Object> result = service().analyze(input(SessionKind.TUTOR));

        List<Map<String, Object>> questions = (List<Map<String, Object>>) result.get("questions");
        assertThat(questions).hasSize(1);
        assertThat(questions.get(0)).containsEntry("kind", "QUESTION").containsEntry("seq", 2);
        assertThat((Map<String, Object>) result.get("questionSummary")).containsEntry("questions", 1);
        assertThat(result.get("personal")).isNull();
        verify(client, never()).structuredCompletion(
                anyString(), anyString(), any(), anyString(), any(), eq("report_personal"), anyInt(), anyDouble(),
                any(), anyString(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void classSessionStillSkipsClassification() throws Exception {
        Map<String, Object> result = service().analyze(input(SessionKind.CLASS));

        assertThat((List<Object>) result.get("questions")).isEmpty();
        assertThat(result.get("questionSummary")).isNull();
        verify(client, never()).structuredCompletion(
                anyString(), anyString(), any(), anyString(), any(), eq("report_classify"), anyInt(), anyDouble(),
                any(), anyString(), any());
    }
}
