package com.qstory.backend.reportanalysis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.playsession.service.PlaySessionService;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.story.service.StoryContentAssemblyService;
import com.qstory.backend.storyreport.SessionKind;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** QA 12-23: 읽기 중에는 말이 없고 읽기 전·후 활동에서만 말한 아이도 분석 근거가 생긴다. */
class ActivityTalkAnalysisTest {

    private final ObjectMapper json = new ObjectMapper();
    private final OpenRouterClient client = mock(OpenRouterClient.class);

    private ReportAnalysisService service() {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().llmModel()).thenReturn("m");
        return new ReportAnalysisService(client, json, config);
    }

    private void answers(String schemaName, String content) throws Exception {
        when(client.structuredCompletion(anyString(), anyString(), any(), anyString(), any(), eq(schemaName), anyInt(), anyDouble(),
                any(), anyString(), any())).thenReturn(new OpenRouterClient.StructuredCompletion(json.readTree(content), "m"));
    }

    private static ActivityTalkReader.Row row(UUID session, String activity, int seq, String question, String child, String reply) {
        return new ActivityTalkReader.Row(session, activity, seq, question, "QDORI", child, reply, "QDORI", "VOICE", false);
    }

    @Test
    void activityTurnsBecomeChildLinesWithTheirOwnSeqAndScene() {
        UUID pre = UUID.randomUUID(), robot = UUID.randomUUID();
        List<Map<String, Object>> turns = ActivityTalkReader.toTurns(List.of(
                row(pre, "PRE_READING", 1, "잠은 왜 잘까?", "꿈 꾸려고", "꿈 좋지! 무슨 꿈 꿔?"),
                row(pre, "PRE_READING", 2, "꿈 좋지! 무슨 꿈 꿔?", " ", null),
                row(robot, "ROBOT", 1, "어떤 로봇을 만들까?", "날개 달린 로봇", "멋지다")));

        assertThat(turns).extracting(t -> t.get("role")).containsExactly(
                "CHARACTER", "CHILD", "CHARACTER", "CHARACTER", "CHILD", "CHARACTER");
        assertThat(turns.getFirst()).containsEntry("seq", ActivityTalkReader.SEQ_BASE + 1)
                .containsEntry("sceneId", "ACTIVITY_PRE_READING").containsEntry("activity", "PRE_READING");
        assertThat(turns.get(1)).containsEntry("text", "꿈 꾸려고").containsEntry("inputMode", "VOICE");
        assertThat(turns.get(4)).containsEntry("sceneId", "ACTIVITY_ROBOT").containsEntry("text", "날개 달린 로봇");
        assertThat(ActivityTalkReader.childLineCount(turns)).isEqualTo(2);
    }

    @Test
    void analysisRunsOnActivityLinesWhenReadingHasNone() throws Exception {
        answers("q39_extract", "{\"notAnalyzed\":[],\"observations\":[{\"key\":\"o1\",\"sceneId\":\"ACTIVITY_ROBOT\","
                + "\"evidenceTurnIds\":[\"t100002\"],\"observation\":\"날개 달린 로봇을 만들고 싶다고 했어요.\","
                + "\"precedingCharacterTurnId\":\"t100001\",\"initiative\":\"SELF\",\"expressionTypes\":[],\"signals\":[]}]}");
        answers("q39_verify", "{\"results\":[{\"key\":\"o1\",\"supported\":true,\"overreach\":false,\"revisedObservation\":null,\"reason\":\"\"}]}");
        answers("q39_cards", "{\"cards\":[]}");
        answers("q39_classify", "{\"results\":[]}");
        List<Map<String, Object>> activity = ActivityTalkReader.toTurns(List.of(
                row(UUID.randomUUID(), "ROBOT", 1, "어떤 로봇을 만들까?", "날개 달린 로봇", null)));

        var analysis = service().analyzeWithModel(new ReportAnalysisService.Input(SessionKind.HOME, List.of(),
                json.createObjectNode(), null, null, null, null, List.of(), activity));

        assertThat((List<?>) analysis.result().get("observations")).hasSize(1);
        verify(client).structuredCompletion(anyString(), anyString(), any(),
                argThat((String payload) -> payload != null && payload.contains("t100002") && payload.contains("ACTIVITY_ROBOT")),
                any(), eq("q39_extract"), anyInt(), anyDouble(), any(), anyString(), any());
    }

    @Test
    void demoWorkerAnalysesATrialWithOnlyActivityTalk() {
        UUID session = UUID.randomUUID();
        DemoReportAnalysisStore store = mock(DemoReportAnalysisStore.class);
        ReportAnalysisService analysis = mock(ReportAnalysisService.class);
        PlaySessionService plays = mock(PlaySessionService.class);
        StoryContentAssemblyService content = mock(StoryContentAssemblyService.class);
        ActivityTalkReader reader = mock(ActivityTalkReader.class);
        DemoReportAnalysisWorker worker = new DemoReportAnalysisWorker(store, analysis, plays, content);
        ReflectionTestUtils.setField(worker, "activityTalk", reader);
        when(store.job(session)).thenReturn(new DemoReportAnalysisStore.Job(session, "HG", null, null));
        when(content.get("HG")).thenReturn(JsonNodeFactory.instance.objectNode());
        when(plays.listAnonymousTurns(session)).thenReturn(List.of());
        when(reader.forAnonymousTrial(session)).thenReturn(List.of(Map.of("seq", 100001, "role", "CHILD", "text", "꿈 꾸려고")));
        when(analysis.analyzeWithModel(any())).thenReturn(new ReportAnalysisService.Analysis(
                Map.of("observations", List.of(), "cards", List.of()), "m"));

        worker.runOne(session);

        verify(analysis).analyzeWithModel(argThat(input -> input.turns().isEmpty() && input.activityTurns().size() == 1));
        verify(store, never()).finish(eq(session), eq("SKIPPED"), any(), any(), any(), any());
    }

    @Test
    void demoAnalysisResponseCarriesActivityTurns() {
        UUID session = UUID.randomUUID(), beta = UUID.randomUUID();
        DemoReportAnalysisStore store = mock(DemoReportAnalysisStore.class);
        PlaySessionService plays = mock(PlaySessionService.class);
        ActivityTalkReader reader = mock(ActivityTalkReader.class);
        DemoReportAnalysisService service = new DemoReportAnalysisService(store, plays);
        ReflectionTestUtils.setField(service, "activityTalk", reader);
        when(plays.anonymousStoryId(session, beta)).thenReturn(java.util.Optional.of("HG"));
        when(store.find(session)).thenReturn(Map.of("status", "READY"));
        when(reader.forAnonymousTrial(session)).thenReturn(List.of(
                Map.of("seq", 100001, "role", "CHARACTER", "text", "어떤 로봇?"),
                Map.of("seq", 100002, "role", "CHILD", "text", "날개 로봇")));

        Map<String, Object> found = service.find(session, beta);

        assertThat(found).containsEntry("status", "READY").containsEntry("activityChildLineCount", 1);
        assertThat((List<?>) found.get("activityTurns")).hasSize(2);
    }
}
