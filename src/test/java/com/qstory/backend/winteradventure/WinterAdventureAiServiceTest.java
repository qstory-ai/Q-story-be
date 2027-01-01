package com.qstory.backend.winteradventure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.realtimeimage.RealtimeImageKind;
import com.qstory.backend.realtimeimage.entity.RealtimeImage;
import com.qstory.backend.realtimeimage.service.RealtimeImageService;
import com.qstory.backend.story.service.StoryRegistry;
import com.qstory.backend.winterorder.WinterAdventure;
import com.qstory.backend.winterorder.WinterAdventureService;
import com.qstory.backend.winterorder.WinterOrder;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 그림책 모험대 대화·작품: 열림 조건, 장면별 처리, 못 알아들었을 때, 그림 한도. */
class WinterAdventureAiServiceTest {

    private final ChildRepository children = mock(ChildRepository.class);
    private final WinterAdventureService adventure = mock(WinterAdventureService.class);
    private final OpenRouterClient ai = mock(OpenRouterClient.class);
    private final RealtimeImageService images = mock(RealtimeImageService.class);
    private final StoryRegistry stories = mock(StoryRegistry.class);
    private final ObjectMapper json = new ObjectMapper();
    private WinterAdventureAiService service;

    private final UUID userId = UUID.randomUUID();
    private final UUID childId = UUID.randomUUID();
    private final LocalDate first = LocalDate.of(2027, 1, 4);

    @BeforeEach
    void setUp() {
        AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
        when(config.providers().openRouter().llmModel()).thenReturn("test-model");
        when(config.requestTimeoutMs()).thenReturn(20_000L);
        service = new WinterAdventureAiService(children, adventure, ai, images, stories, json, config);
        Child child = new Child();
        child.setId(childId);
        when(children.findByIdAndParent_Id(childId, userId)).thenReturn(Optional.of(child));
        WinterOrder order = new WinterOrder();
        order.setAccessStartsOn(first);
        order.setAccessEndsOn(WinterAdventure.lastDay(first));
        when(adventure.openPass(userId)).thenReturn(Optional.of(order));
        when(adventure.today()).thenReturn(first.plusDays(4));
        when(adventure.storyIdOf(anyInt())).thenReturn(Optional.of("SN"));
    }

    private void answer(String body) throws Exception {
        JsonNode content = json.readTree(body);
        when(ai.structuredCompletion(anyString(), anyString(), anyList(), anyString(), any(), anyString(), anyInt(), anyDouble(),
                any(), anyString(), any())).thenReturn(new OpenRouterClient.StructuredCompletion(content, "test-model"));
    }

    private static WinterAdventureAiDtos.ChatRequest chat(String scene, String text, Integer slot) {
        return new WinterAdventureAiDtos.ChatRequest(scene, text, List.of(), null, null, slot);
    }

    private ApiException error(Runnable call) {
        return assertThrows(ApiException.class, call::run);
    }

    @Test
    void someoneElsesChildIsNotFound() {
        ApiException e = error(() -> service.chat(UUID.randomUUID(), childId, 1, chat("SUMMER", "바다", null)));
        assertEquals(ErrorCode.NOT_FOUND, e.code());
    }

    @Test
    void noPassIsPaymentRequired() {
        when(adventure.openPass(userId)).thenReturn(Optional.empty());
        ApiException e = error(() -> service.chat(userId, childId, 1, chat("SUMMER", "바다", null)));
        assertEquals(ErrorCode.ENTITLEMENT_REQUIRED, e.code());
    }

    @Test
    void fridayIsLockedOnWednesday() {
        when(adventure.today()).thenReturn(first.plusDays(2));
        assertEquals(ErrorCode.STORY_NOT_YET_OPEN,
                error(() -> service.chat(userId, childId, 1, chat("DESIGN", "수영장", 0))).code());
        // 수요일 대화는 열려 있다
        assertEquals(ErrorCode.VALIDATION_FAILED,
                error(() -> service.chat(userId, childId, 1, chat("SUMMER", " ", null))).code());
    }

    @Test
    void weekWithoutContentIsNotAvailable() {
        when(adventure.today()).thenReturn(first.plusDays(14));
        ApiException e = error(() -> service.chat(userId, childId, 2, chat("SUMMER", "바다", null)));
        assertEquals(ErrorCode.STORY_NOT_AVAILABLE, e.code());
    }

    @Test
    void unknownSceneAndSlotAreRejected() {
        assertEquals(ErrorCode.VALIDATION_FAILED,
                error(() -> service.chat(userId, childId, 1, chat("PARTY", "바다", null))).code());
        assertEquals(ErrorCode.VALIDATION_FAILED,
                error(() -> service.chat(userId, childId, 1, chat("DESIGN", "수영장", 3))).code());
    }

    @Test
    void misheardAnswerKeepsNothing() throws Exception {
        answer("""
                {"reply":"응? 다시 한 번 말해 줄래?","understood":false,"note":"바다","idea":"모래성","photo":null,
                 "needsHelp":false,"nextQuestion":null,"alsoNotes":["물총"]}
                """);
        WinterAdventureAiDtos.ChatReply reply = service.chat(userId, childId, 1, chat("SUMMER", "음…", null));
        assertFalse(reply.understood());
        assertNull(reply.note());
        assertNull(reply.idea());
        assertTrue(reply.alsoNotes().isEmpty());
        assertEquals("SN-SPK-DONGGLE", reply.speakerId());
    }

    @Test
    void designSlotGivesNextQuestionButLastSlotDoesNot() throws Exception {
        answer("""
                {"reply":"수영장이라니 시원하겠다!","understood":true,"note":"수영장","idea":null,"photo":null,
                 "needsHelp":false,"nextQuestion":"그 수영장에서 어떻게 놀 수 있을까?","alsoNotes":["미끄럼틀","튜브","풍선"]}
                """);
        WinterAdventureAiDtos.ChatReply first = service.chat(userId, childId, 1, chat("DESIGN", "수영장", 0));
        assertEquals("수영장", first.note());
        assertEquals("그 수영장에서 어떻게 놀 수 있을까?", first.nextQuestion());
        assertEquals(2, first.alsoNotes().size());
        assertEquals("SN-SPK-GUIDE", first.speakerId());

        WinterAdventureAiDtos.ChatReply last = service.chat(userId, childId, 1, chat("DESIGN", "시원해", 2));
        assertNull(last.nextQuestion());
        assertTrue(last.alsoNotes().isEmpty());
    }

    @Test
    void helpNeedsNoChildText() throws Exception {
        answer("""
                {"reply":"나는 이 사진을 보니까 빙수가 궁금해졌어.","understood":false,"note":null,"idea":null,"photo":null,
                 "needsHelp":false,"nextQuestion":null,"alsoNotes":[]}
                """);
        WinterAdventureAiDtos.ChatReply reply = service.chat(userId, childId, 1, chat("HELP", null, null));
        assertTrue(reply.understood());
        assertEquals("SN-SPK-GUIDE", reply.speakerId());
    }

    @Test
    void workSummaryDoesNotDraw() throws Exception {
        answer("""
                {"title":"동글이의 수박 수영장","summary":"이렇게 만들어서 보내 줄까?","story":"이야기","reaction":"차가워!",
                 "aftertale":"작아지는 거 아니야?","imageScene":"a pool"}
                """);
        WinterAdventureAiDtos.WorkReply reply = service.work(userId, childId, 1,
                new WinterAdventureAiDtos.WorkRequest(List.of("수박 수영장", "", "시원해"), null, null, false));
        assertEquals("동글이의 수박 수영장", reply.title());
        assertNull(reply.story());
        assertNull(reply.imageJobId());
        verify(images, never()).reserve(any(), any(), any(), any(), anyInt());
    }

    @Test
    void workDrawsUntilCapThenReusesLastPicture() throws Exception {
        answer("""
                {"title":"","summary":"요약","story":"이야기","reaction":"차가워!","aftertale":"반전","imageScene":"a pool"}
                """);
        RealtimeImage job = mock(RealtimeImage.class);
        UUID jobId = UUID.randomUUID();
        when(job.getId()).thenReturn(jobId);
        when(images.reserve(any(), eq("SN"), eq("WINTER-W1-CREATE"), eq(RealtimeImageKind.ACTIVITY), eq(5))).thenReturn(job);
        WinterAdventureAiDtos.WorkRequest request =
                new WinterAdventureAiDtos.WorkRequest(List.of("수영장"), "바다", null, true);

        WinterAdventureAiDtos.WorkReply drawn = service.work(userId, childId, 1, request);
        assertEquals(jobId, drawn.imageJobId());
        assertEquals("동글이의 수영장", drawn.title());
        assertEquals("이야기", drawn.story());

        RealtimeImage ready = mock(RealtimeImage.class);
        when(ready.getId()).thenReturn(jobId);
        when(ready.getImageUrl()).thenReturn("https://cdn.example/a.png");
        when(images.reserve(any(), any(), any(), any(), anyInt())).thenReturn(null);
        when(images.latestReady(any(), eq("WINTER-W1-CREATE"))).thenReturn(Optional.of(ready));
        WinterAdventureAiDtos.WorkReply reused = service.work(userId, childId, 1, request);
        assertEquals("https://cdn.example/a.png", reused.imageUrl());
    }

    @Test
    void workAtWeeklyCapStopsBeforeWritingNewText() {
        when(images.countActive(any(), eq("WINTER-W1-CREATE"))).thenReturn(5L);
        ApiException e = error(() -> service.work(userId, childId, 1,
                new WinterAdventureAiDtos.WorkRequest(List.of("수영장"), null, null, true)));
        assertEquals(ErrorCode.ADVENTURE_IMAGE_LIMIT, e.code());
        verify(ai, never()).structuredCompletion(anyString(), anyString(), anyList(), anyString(), any(), anyString(), anyInt(),
                anyDouble(), any(), anyString(), any());
        verify(images, never()).reserve(any(), any(), any(), any(), anyInt());
    }

    @Test
    void summaryStillWorksAtWeeklyCap() throws Exception {
        answer("""
                {"title":"t","summary":"요약","story":"s","reaction":"r","aftertale":"a","imageScene":"x"}
                """);
        when(images.countActive(any(), any())).thenReturn(5L);
        assertEquals("요약", service.work(userId, childId, 1,
                new WinterAdventureAiDtos.WorkRequest(List.of("수영장"), null, null, false)).summary());
    }

    @Test
    void emptyDesignIsRejected() {
        assertEquals(ErrorCode.VALIDATION_FAILED, error(() -> service.work(userId, childId, 1,
                new WinterAdventureAiDtos.WorkRequest(List.of(" "), null, null, false))).code());
    }
}
