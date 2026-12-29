package com.qstory.backend.winteradventure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.winterorder.WinterAdventure;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 주간 리포트 정리 글: 인용은 원문 그대로, 관찰은 두 개까지, 직접 넣은 글은 그대로, 하는 중이면 기다림. */
class WinterAdventureInsightsServiceTest {

    private final WinterAdventureStepRepository steps = mock(WinterAdventureStepRepository.class);
    private final WinterAdventureReportRepository reports = mock(WinterAdventureReportRepository.class);
    private final ChildRepository children = mock(ChildRepository.class);
    private final OpenRouterClient ai = mock(OpenRouterClient.class);
    private final QaAccessService access = mock(QaAccessService.class);
    private final ObjectMapper json = new ObjectMapper();
    private final Instant now = Instant.parse("2027-01-09T03:00:00Z");
    private final UUID childId = UUID.randomUUID();
    private Child child;
    private WinterAdventureInsightsService service;

    @BeforeEach
    void setUp() {
        child = new Child();
        child.setId(childId);
        child.setName("김아름");
        when(children.findById(childId)).thenReturn(Optional.of(child));
        when(reports.findByChild_IdAndWeek(any(), anyInt())).thenReturn(Optional.empty());
        when(reports.save(any())).thenAnswer(call -> call.getArgument(0));
        service = new WinterAdventureInsightsService(steps, reports, children, ai, access, json, "test-model",
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private WinterAdventureStep row(WinterAdventure.Step step, Map<String, Object> payload, Instant updated) {
        return WinterAdventureStep.builder().child(child).week(1).step(step).payload(payload)
                .completedAt(updated).updatedAt(updated).build();
    }

    private void answer(String body) throws Exception {
        when(ai.structuredCompletion(anyString(), anyString(), anyList(), anyString(), any(), anyString(), anyInt(), anyDouble(),
                any(), anyString(), any())).thenReturn(new OpenRouterClient.StructuredCompletion(json.readTree(body), "test-model"));
    }

    private static final String GOOD = """
            {"highlight":{"quoteId":"T2","context":"동글이에게 여름을 알려 주다가","body":"이 질문이 금요일 선물로 이어졌어요."},
             "observations":[
               {"title":"동글이가 녹을까 봐 물어봤어요","body":"수요일에 물었어요.","quoteId":"T2"},
               {"title":"같은 근거","body":"겹쳐요.","quoteId":"T2"},
               {"title":"없는 말","body":"지어낸 근거예요.","quoteId":"T9"},
               {"title":"수영장을 골랐어요","body":"금요일에 골랐어요.","quoteId":"C1"}],
             "talk":{"opener":"아름아, 동글이 수영장에 들어가 보면 어떨까?","hint":"그림을 같이 보며 물어봐 주세요.",
               "prompts":[{"kind":"상상","text":"뭐가 더 있으면 좋을까?"},{"kind":"경험 연결","text":"a"},{"kind":"x","text":"b"}],
               "together":{"title":"얼음 녹이기","body":"얼음을 손에 올려 봐요.","minutes":3}}}
            """;

    @Test
    void quotesAreVerbatimAndInventedEvidenceIsDropped() throws Exception {
        answer(GOOD);
        List<WinterAdventureStep> rows = List.of(
                row(WinterAdventure.Step.TALK, Map.of("summer", "바다에 갔어", "question", "동글이는 여름에 녹아?",
                        "turns", List.of(Map.of("from", "child", "text", "바다에 갔어"), Map.of("from", "friend", "text", "우와"))),
                        now.minusSeconds(7200)),
                row(WinterAdventure.Step.CREATE, Map.of("design", List.of("수영장"), "imageUrl", "https://cdn.example/w.png",
                        "turns", List.of(Map.of("from", "child", "text", "수박 수영장"))), now.minusSeconds(3600)));

        Map<String, Object> insights = service.generate(rows);

        @SuppressWarnings("unchecked")
        Map<String, Object> highlight = (Map<String, Object>) insights.get("highlight");
        assertEquals("동글이는 여름에 녹아?", highlight.get("quote"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> observations = (List<Map<String, Object>>) insights.get("observations");
        assertEquals(2, observations.size());
        assertEquals("수영장을 골랐어요", observations.get(1).get("title"));
        @SuppressWarnings("unchecked")
        Map<String, Object> talk = (Map<String, Object>) insights.get("talk");
        assertEquals("https://cdn.example/w.png", talk.get("imageUrl"));
        assertEquals(2, ((List<?>) talk.get("prompts")).size());
        assertEquals("AUTO", insights.get("source"));
    }

    @Test
    void onlyChildUtterancesAreCollectedOnce() {
        List<WinterAdventureInsightsService.Utterance> said = WinterAdventureInsightsService.utterances(List.of(
                row(WinterAdventure.Step.TALK, Map.of("summer", "바다", "turns",
                        List.of(Map.of("from", "child", "text", "바다"), Map.of("from", "friend", "text", "우와 바다"))), now)));
        assertEquals(1, said.size());
        assertEquals("T1", said.get(0).id());
    }

    @Test
    void manualInsightsAreNeverReplacedAutomatically() {
        WinterAdventureReport manual = WinterAdventureReport.builder().insights(Map.of("talk", Map.of("opener", "x")))
                .updatedAt(now.minusSeconds(99999)).build();
        assertFalse(WinterAdventureInsightsService.needsRefresh(manual, now));
        WinterAdventureReport auto = WinterAdventureReport.builder().insights(Map.of("source", "AUTO"))
                .updatedAt(now.minusSeconds(99999)).build();
        assertTrue(WinterAdventureInsightsService.needsRefresh(auto, now));
        assertFalse(WinterAdventureInsightsService.needsRefresh(auto, now.minusSeconds(999999)));
    }

    @Test
    void waitsWhileTheChildIsStillPlaying() {
        when(steps.findByUpdatedAtAfterOrderByUpdatedAtAsc(any())).thenReturn(List.of(
                row(WinterAdventure.Step.TALK, Map.of("summer", "바다"), now.minusSeconds(300))));
        assertEquals(0, service.refreshStale());
        verify(ai, never()).structuredCompletion(anyString(), anyString(), anyList(), anyString(), any(), anyString(), anyInt(),
                anyDouble(), any(), anyString(), any());
    }

    @Test
    void staleWeekGetsInsights() throws Exception {
        answer(GOOD);
        when(steps.findByUpdatedAtAfterOrderByUpdatedAtAsc(any())).thenReturn(List.of(
                row(WinterAdventure.Step.TALK, Map.of("question", "동글이는 여름에 녹아?", "summer", "바다"), now.minusSeconds(7200))));
        assertEquals(1, service.refreshStale());
        verify(reports).save(any());
    }

    @Test
    void highlightWithoutRealQuoteIsLeftOut() throws Exception {
        Map<String, Object> insights = WinterAdventureInsightsService.shape(json.readTree("""
                {"highlight":{"quoteId":null,"context":"c","body":"b"},"observations":[],"talk":{"opener":"","hint":"",
                 "prompts":[],"together":{"title":"","body":"","minutes":0}}}
                """), List.of(), Map.of());
        assertNull(insights.get("highlight"));
        assertNull(insights.get("talk"));
    }
}
