package com.qstory.backend.reportanalysis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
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

/** 장면 대화 거리(함께 살펴보기)에 외국어가 섞이면 다시 만들고, 그래도 남으면 그 단어만 지운다(운영 12-27 "davvero"). */
class ReportAnalysisCommonLanguageTest {

    private static final String MODEL = "google/gemini-3.6-flash";
    private static final String MIXED = "{\"scenes\":[{\"sceneId\":\"S1\",\"openingLine\":\"단이가 대신 자 달라고 했네.\","
            + "\"followUps\":[{\"type\":\"POSSIBILITY\",\"text\":\"만약 두두가 davvero 진짜로 대신 자 준다면 어떤 일이 일어날까?\"}]}]}";
    private static final String CLEAN = "{\"scenes\":[{\"sceneId\":\"S1\",\"openingLine\":\"단이가 대신 자 달라고 했네.\","
            + "\"followUps\":[{\"type\":\"POSSIBILITY\",\"text\":\"만약 두두가 진짜로 대신 자 준다면 어떤 일이 일어날까?\"}]}]}";

    private final ObjectMapper json = new ObjectMapper();
    private final OpenRouterClient client = mock(OpenRouterClient.class);

    private ReportAnalysisService service() {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().llmModel()).thenReturn(MODEL);
        return new ReportAnalysisService(client, json, config);
    }

    private void commonAnswers(String first, String second) throws Exception {
        when(client.structuredCompletion(
                anyString(), anyString(), any(), anyString(), any(), eq("q39_common"), anyInt(), anyDouble(),
                any(), anyString(), any()))
                .thenReturn(new OpenRouterClient.StructuredCompletion(json.readTree(first), MODEL),
                        new OpenRouterClient.StructuredCompletion(json.readTree(second), MODEL));
    }

    private ReportAnalysisService.Input classInput() throws Exception {
        JsonNode content = json.readTree("{\"generatedContent\":{\"scenes\":[{\"id\":\"S1\",\"title\":\"비밀 부탁\"}]},"
                + "\"packageData\":{\"story\":{\"title\":\"나 대신 좀 자 줘\"},"
                + "\"routeContext\":{\"anchors\":{\"A1\":{\"sceneId\":\"S1\"}}}}}");
        return new ReportAnalysisService.Input(SessionKind.CLASS,
                List.of(Map.of("seq", 1, "role", "SYSTEM", "sceneId", "S1", "event", "READ")),
                content, null, null, null, null, null, null);
    }

    @SuppressWarnings("unchecked")
    private static String firstFollowUp(Map<String, Object> result) {
        List<Map<String, Object>> scenes = (List<Map<String, Object>>) result.get("commonScenes");
        List<Map<String, Object>> followUps = (List<Map<String, Object>>) scenes.get(0).get("followUps");
        return String.valueOf(followUps.get(0).get("text"));
    }

    @Test
    void foreignWordInSceneQuestionsIsRegeneratedOnce() throws Exception {
        commonAnswers(MIXED, CLEAN);

        Map<String, Object> result = service().analyze(classInput());

        assertThat(firstFollowUp(result)).isEqualTo("만약 두두가 진짜로 대신 자 준다면 어떤 일이 일어날까?");
        verify(client, times(2)).structuredCompletion(
                anyString(), anyString(), any(), anyString(), any(), eq("q39_common"), anyInt(), anyDouble(),
                any(), anyString(), any());
    }

    @Test
    void foreignWordLeftAfterRetryIsRemovedInsteadOfFailingTheReport() throws Exception {
        commonAnswers(MIXED, MIXED);

        Map<String, Object> result = service().analyze(classInput());

        assertThat(firstFollowUp(result)).isEqualTo("만약 두두가 진짜로 대신 자 준다면 어떤 일이 일어날까?");
    }

    @Test
    void keysTypesAndSceneIdsAreLeftAlone() throws Exception {
        JsonNode cleaned = ReportAnalysisService.withoutForeignWords(json.readTree(
                "{\"scenes\":[{\"sceneId\":\"SCENE_four\",\"followUps\":[{\"type\":\"POSSIBILITY\",\"text\":\"정말 davvero 멋져\"}]}]}"));

        assertThat(cleaned.at("/scenes/0/sceneId").asText()).isEqualTo("SCENE_four");
        assertThat(cleaned.at("/scenes/0/followUps/0/type").asText()).isEqualTo("POSSIBILITY");
        assertThat(cleaned.at("/scenes/0/followUps/0/text").asText()).isEqualTo("정말 멋져");
    }
}
