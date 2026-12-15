package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.conversationrecord.ConversationInputMode;
import com.qstory.backend.conversationrecord.ConversationRecordKind;
import com.qstory.backend.conversationrecord.entity.ConversationRecord;
import com.qstory.backend.conversationrecord.repository.ConversationRecordRepository;
import com.qstory.backend.conversationrecord.service.ConversationRecordService;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.realtimeimage.service.RealtimeImageService;
import com.qstory.backend.realtimeimage.RealtimeImageKind;
import com.qstory.backend.realtimeimage.entity.RealtimeImage;
import com.qstory.backend.story.*;
import com.qstory.backend.story.service.StoryRegistryService;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

/** 꼬마 기자단 신문은 화면 메모가 아니라 대화 원장의 인터뷰로 만들고, 만든 결과는 activity_work에 남는다. */
class ReporterActivityRecordTest {
    private final UUID session = UUID.randomUUID();
    private final UUID child = UUID.randomUUID();
    private final CurrentUser parent = new CurrentUser(UUID.randomUUID(), Role.PARENT, null, false, 0, Instant.now());

    private final StoryRegistryService registry = mock(StoryRegistryService.class);
    private final ActivityContextService context = mock(ActivityContextService.class);
    private final CurrentUserResolver users = mock(CurrentUserResolver.class);
    private final OpenRouterClient ai = mock(OpenRouterClient.class);
    private final AppProperties config = mock(AppProperties.class);
    private final ConversationRecordService records = mock(ConversationRecordService.class);
    private final ConversationRecordRepository ledger = mock(ConversationRecordRepository.class);
    private final ActivityWorkRecordRepository works = mock(ActivityWorkRecordRepository.class);
    private final RealtimeImageService images = mock(RealtimeImageService.class);
    private final ActivityWorkController controller = new ActivityWorkController(registry, context, users, ai,
            images, config, records, new ActivityRecordReader(ledger), works);

    private StoryManifest story() {
        return new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1",
                Map.of("DUDU", new CastEntry("SLEEP-SPK-DUDU", "character", "두두", "voice", "profile", "direction", null)), false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("REPORTER"), List.of()));
    }

    private long recordOrder;

    private ConversationRecord row(ConversationRecordKind kind, String child, String response, String route) {
        return ConversationRecord.builder().id(UUID.randomUUID()).recordedAt(Instant.EPOCH.plusSeconds(recordOrder++)).kind(kind).sessionId(session)
                .storyId("SLEEP").sceneId("REPORTER").activity("REPORTER").inputMode(ConversationInputMode.VOICE)
                .childText(child).responseText(response).route(route).userId(parent.userId()).build();
    }

    private void given() {
        when(users.currentOrNull()).thenReturn(parent);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), eq(parent)))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "REPORTER", "SLEEP-SPK-DUDU", List.of(), List.of(), List.of(), null, null));
        when(context.facts(any())).thenReturn("등록된 대본");
        when(config.requestTimeoutMs()).thenReturn(40_000L);
    }

    @Test void latestWindowIsRestoredToConversationOrder() {
        var first = row(ConversationRecordKind.COMPANION_TURN, "처음 생각", "처음 답", "ANSWER");
        var correction = row(ConversationRecordKind.COMPANION_TURN, "마지막 수정", "수정 답", "ANSWER");
        when(ledger.findTop40BySessionIdAndActivityAndUserIdOrderByRecordedAtDesc(session, "REPORTER", parent.userId()))
                .thenReturn(List.of(correction, first));
        assertThat(new ActivityRecordReader(ledger).read(session, "REPORTER", parent).turns())
                .extracting(ActivityRecordReader.Turn::question).containsExactly("처음 생각", "마지막 수정");
    }

    enum ImageMode { AVAILABLE, DISABLED, UNAVAILABLE }

    @ParameterizedTest @EnumSource(ImageMode.class)
    void paperUsesLedgerInterviewsAndStoresTheResult(ImageMode imageMode) {
        given();
        UUID imageId = UUID.randomUUID();
        if (imageMode == ImageMode.AVAILABLE) {
            when(images.reserve(session, "SLEEP", "ACTIVITY-REPORTER", RealtimeImageKind.ACTIVITY))
                    .thenReturn(RealtimeImage.builder().id(imageId).build());
            when(ai.generateActivityImagePrompt(eq("REPORTER"), anyString(), anyList(), anyList(), any())).thenReturn("A friendly robot sleeping.");
        } else if (imageMode == ImageMode.UNAVAILABLE) {
            when(images.reserve(session, "SLEEP", "ACTIVITY-REPORTER", RealtimeImageKind.ACTIVITY)).thenThrow(new IllegalStateException("offline"));
        }
        when(ledger.findTop40BySessionIdAndActivityAndUserIdOrderByRecordedAtDesc(session, "REPORTER", parent.userId())).thenReturn(List.of(
                row(ConversationRecordKind.ACTIVITY_QUESTION, "", "안녕, 나는 두두야. 뭐가 궁금해?", null),
                row(ConversationRecordKind.COMPANION_TURN, "왜 잠을 안 자?", "잠자는 시간이 아까웠거든.", "ANSWER"),
                row(ConversationRecordKind.COMPANION_TURN, "칼 가지고 놀래", "그건 위험해. 다른 얘기 하자.", "GENTLE_REDIRECT"),
                row(ConversationRecordKind.COMPANION_TURN, "꿈은 꿔?", "응, 하늘을 나는 꿈!", "ANSWER"),
                row(ConversationRecordKind.ACTIVITY_THOUGHT, "두두도 잠이 필요해", null, null)));
        when(works.countOtherSessionsOfChild(parent.userId(), "REPORTER", child, session)).thenReturn(1L);
        when(ai.generateReporterPaper(any(), any())).thenReturn(new OpenRouterClient.ReporterPaper(
                "두두가 잠을 안 잔 까닭", "본문", "두두의 방", "왜 안 잤을까?", List.of(1), "꿈을 물어본 게 멋졌어!",
                "기자님은 두두도 잠이 필요하다고 했어요.", "model-a"));

        var result = controller.generate("SLEEP", new ActivityWorkController.WorkRequest(
                "REPORTER", List.of("화면이 보낸 가짜 메모"), session, "SLEEP-SPK-DUDU", "두두도 잠이 필요해", child, null, null));

        var input = ArgumentCaptor.forClass(OpenRouterClient.ReporterPaperInput.class);
        verify(ai).generateReporterPaper(input.capture(), any());
        assertThat(input.getValue().interviews()).extracting(OpenRouterClient.ReporterInterview::question)
                .containsExactly("왜 잠을 안 자?", "꿈은 꿔?");
        assertThat(input.getValue().guestName()).isEqualTo("두두");
        assertThat(input.getValue().thought()).isEqualTo("두두도 잠이 필요해");
        verify(records).recordActivityThought(eq("SLEEP"), eq("REPORTER"), eq("두두도 잠이 필요해"), argThat(a -> session.equals(a.sessionId())));

        @SuppressWarnings("unchecked") var paper = (Map<String, Object>) result.get("paper");
        assertThat(paper.get("interviews")).isEqualTo(List.of(Map.of("question", "꿈은 꿔?", "answer", "응, 하늘을 나는 꿈!")));
        assertThat(paper).containsEntry("articleNumber", 2).containsEntry("articleLabel", "두 번째 기사")
                .containsEntry("caption", "두두의 방").containsEntry("editorComment", "꿈을 물어본 게 멋졌어!")
                .containsEntry("thought", "기자님은 두두도 잠이 필요하다고 했어요.");

        var saved = ArgumentCaptor.forClass(ActivityWorkRecord.class);
        verify(works).save(saved.capture());
        assertThat(saved.getValue().getSessionId()).isEqualTo(session);
        assertThat(saved.getValue().getChildId()).isEqualTo(child);
        assertThat(saved.getValue().getUserId()).isEqualTo(parent.userId());
        assertThat(saved.getValue().getTitle()).isEqualTo("두두가 잠을 안 잔 까닭");
        assertThat(saved.getValue().getPromptVersion()).isEqualTo(OpenRouterClient.REPORTER_PAPER_VERSION);
        assertThat(result.get("id")).isEqualTo(saved.getValue().getId());
        if (imageMode == ImageMode.AVAILABLE) {
            assertThat(result).containsEntry("imageJobId", imageId.toString());
            assertThat(saved.getValue().getLayout()).containsEntry("imageJobId", imageId.toString());
            @SuppressWarnings("unchecked") var prompt = ArgumentCaptor.forClass(java.util.function.Supplier.class);
            verify(images).generateAsync(any(), prompt.capture(), eq(List.of()), any());
            assertThat((String) prompt.getValue().get()).contains("flat 2D art", "A friendly robot sleeping.");
            verify(ai).generateActivityImagePrompt(eq("REPORTER"), eq("나 대신 좀 자 줘!"),
                    eq(List.of("두두가 잠을 안 잔 까닭", "본문", "두두의 방")), anyList(), any());
        } else {
            assertThat(result.get("imageJobId")).isNull();
            assertThat(saved.getValue().getLayout()).doesNotContainKey("imageJobId");
        }
    }

    @Test void anonymousReaderOnlySeesAnonymousRowsAndEmptyInterviewIsRejected() {
        when(users.currentOrNull()).thenReturn(null);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "REPORTER", "SLEEP-SPK-DUDU", List.of(), List.of(), List.of(), null, null));
        when(ledger.findTop40BySessionIdAndActivityAndUserIdIsNullOrderByRecordedAtDesc(session, "REPORTER")).thenReturn(List.of());
        assertThatThrownBy(() -> controller.generate("SLEEP", new ActivityWorkController.WorkRequest(
                "REPORTER", List.of(), session, "SLEEP-SPK-DUDU", null, null, null, null))).isInstanceOf(ApiException.class);
        verify(ledger, never()).findTop40BySessionIdAndActivityAndUserIdOrderByRecordedAtDesc(any(), any(), any());
        verifyNoInteractions(ai, works);
    }

    @Test void characterOpeningQuestionIsRecordedInTheSession() {
        given();
        when(ai.generateActivityQuestion(any(), any())).thenReturn("안녕, 나는 두두야!");
        controller.question("SLEEP", new ActivityWorkController.QuestionRequest("REPORTER", "", "SLEEP-SPK-DUDU",
                List.of(), List.of(), session, child, null, null));
        verify(records).recordActivityQuestion(eq("SLEEP"), eq("REPORTER"), eq("SLEEP-SPK-DUDU"), eq("안녕, 나는 두두야!"),
                eq(OpenRouterClient.ACTIVITY_QUESTION_VERSION), argThat(a -> session.equals(a.sessionId()) && child.equals(a.childId())
                        && parent.userId().equals(a.userId())));
    }

    @Test void hintsSkipQuestionsAlreadyAskedInTheLedger() {
        given();
        when(ledger.findTop40BySessionIdAndActivityAndUserIdOrderByRecordedAtDesc(session, "REPORTER", parent.userId())).thenReturn(List.of(
                row(ConversationRecordKind.COMPANION_TURN, "왜 잠을 안 자?", "아까워서.", "ANSWER")));
        when(ai.generateReporterHints(anyString(), anyString(), anyString(), anyList(), isNull(), any())).thenReturn(List.of("꿈은 꿔?"));
        assertThat(controller.hints("SLEEP", new ActivityWorkController.HintRequest("REPORTER", "SLEEP-SPK-DUDU", session)))
                .containsEntry("hints", List.of("꿈은 꿔?"));
        verify(ai).generateReporterHints(eq("나 대신 좀 자 줘!"), eq("등록된 대본"), eq("두두"),
                eq(List.of(new OpenRouterClient.ReporterInterview("왜 잠을 안 자?", "아까워서."))), isNull(), any());
    }

    @Test void hintsPassTheSelectedAngleAlongsideTheLedgerAnswers() {
        given();
        when(ledger.findTop40BySessionIdAndActivityAndUserIdOrderByRecordedAtDesc(session, "REPORTER", parent.userId())).thenReturn(List.of(
                row(ConversationRecordKind.COMPANION_TURN, "잠을 잘 수 있었어?", "잠이 오지 않았어요.", "ANSWER")));
        when(ai.generateReporterHints(anyString(), anyString(), anyString(), anyList(), anyString(), any())).thenReturn(List.of("어떤 마음이었어?"));
        controller.hints("SLEEP", new ActivityWorkController.HintRequest("REPORTER", "SLEEP-SPK-DUDU", session, "단이 대신 잠자기"));
        verify(ai).generateReporterHints(eq("나 대신 좀 자 줘!"), eq("등록된 대본"), eq("두두"),
                eq(List.of(new OpenRouterClient.ReporterInterview("잠을 잘 수 있었어?", "잠이 오지 않았어요."))), eq("단이 대신 잠자기"), any());
    }

    @Test void oversizedAngleIsRejectedBeforeLoadingAStoryOrCallingTheProvider() {
        assertThatThrownBy(() -> controller.hints("SLEEP", new ActivityWorkController.HintRequest("REPORTER", "SLEEP-SPK-DUDU", session, "가".repeat(241))))
                .isInstanceOf(ApiException.class);
        verifyNoInteractions(ai, registry, ledger);
    }

    @Test void articleLabelsCountInKorean() {
        assertThat(ActivityWorkController.articleLabel(1)).isEqualTo("첫 기사");
        assertThat(ActivityWorkController.articleLabel(3)).isEqualTo("세 번째 기사");
        assertThat(ActivityWorkController.articleLabel(12)).isEqualTo("12번째 기사");
    }
}
