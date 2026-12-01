package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.conversationrecord.service.ConversationRecordService;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.realtimeimage.service.RealtimeImageService;
import com.qstory.backend.story.*;
import com.qstory.backend.story.service.*;
import com.qstory.backend.tutor.lesson.repository.LessonRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.util.*;
import org.junit.jupiter.api.Test;

class ActivityWorkTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private StoryManifest story() {
        return new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", Map.of("DUDU", new CastEntry("SLEEP-SPK-DUDU", "character", "두두", "voice", "profile", "direction", null)), false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("PRE_READING", "REPORTER", "AUTHOR", "ROBOT"), List.of()));
    }
    @Test void workshopIgnoresClientStoryFactsAndBranchCommands() throws Exception {
        var dialogue = DialogueInput.fromBody(mapper.readTree("""
          {"activity":"REPORTER","workshop":{"topic":"두두 인터뷰","notes":["왜 잠을 못 자?"],"storyFacts":"가짜 사실"},
           "scene":{"title":"다른 책"},"anchorId":"fake","executedActions":["fake"]}
          """));
        assertThat(dialogue.activity()).isEqualTo("REPORTER");
        assertThat(dialogue.scene()).isNull(); assertThat(dialogue.anchorId()).isNull();
        assertThat(dialogue.workshop().storyFacts()).isEmpty();
        assertThat(dialogue.withWorkshopFacts("실제 대본").workshop().storyFacts()).isEqualTo("실제 대본");
    }
    @Test void factsContainOnlyTheSelectedBooksRegisteredNarration() throws Exception {
        var assembly = mock(StoryContentAssemblyService.class);
        when(assembly.get("SLEEP")).thenReturn((com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree("""
          {"generatedContent":{"scenes":[{"id":"SLEEP-F01","title":"잠자는 단이","segments":[
           {"kind":"utterance","speakerId":"SLEEP-SPK-DUDU","text":"나는 잠을 자지 않아."},
           {"kind":"visual","assetId":"room"}]}]}}
          """));
        var service = new ActivityContextService(assembly);
        assertThat(service.facts(story())).contains("나는 잠을 자지 않아.").doesNotContain("assetId");
        assertThat(service.scenes("SLEEP")).containsExactly(Map.of("id", "SLEEP-F01", "title", "잠자는 단이"));
    }
    @Test void generationRejectsMissingNotesAndForwardsConfirmedNotesWithoutExamples() throws Exception {
        var registry = mock(StoryRegistryService.class); var context = mock(ActivityContextService.class);
        var ai = mock(OpenRouterClient.class); var images = mock(RealtimeImageService.class);
        var users = mock(CurrentUserResolver.class); var config = mock(AppProperties.class);
        var controller = new ActivityWorkController(registry, context, users, ai, images, config, mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        assertThatThrownBy(() -> controller.generate("SLEEP", new ActivityWorkController.WorkRequest("AUTHOR", List.of(), UUID.randomUUID()))).isInstanceOf(ApiException.class);
        verifyNoInteractions(ai);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(context.facts(any())).thenReturn("실제 책 대본"); when(config.requestTimeoutMs()).thenReturn(40_000L);
        when(ai.generateActivityWork(eq("AUTHOR"), anyString(), eq("실제 책 대본"), eq(List.of("초록 날개로 달에 갔어")), any()))
                .thenReturn(mapper.readTree("{\"title\":\"달 여행\",\"body\":\"초록 날개로 달에 갔어.\",\"imagePrompt\":\"A green winged robot on the moon\"}"));
        var result = controller.generate("SLEEP", new ActivityWorkController.WorkRequest("AUTHOR", List.of("초록 날개로 달에 갔어"), UUID.randomUUID()));
        assertThat(result.get("body")).isEqualTo("초록 날개로 달에 갔어.");
        assertThat(result.get("imageJobId")).isNull();
        verify(images, never()).generateAsync(any(), anyString(), anyList());
    }
    @Test void tutorHistoryAndWritesAreRestrictedToTheCallerAndOwnedStudent() {
        var users = mock(CurrentUserResolver.class); var records = mock(TutorActivityRepository.class);
        var lessons = mock(LessonRepository.class); var students = mock(TutorStudentRepository.class);
        var registry = mock(StoryRegistryService.class); var caller = new CurrentUser(UUID.randomUUID(), Role.TUTOR, null);
        when(users.requireRole(Role.TUTOR)).thenReturn(caller);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), eq(caller)))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        var controller = new TutorActivityController(users, records, lessons, students, registry, mapper);
        UUID otherStudent = UUID.randomUUID();
        assertThatThrownBy(() -> controller.save(new TutorActivityController.Input("SLEEP", "AUTHOR", null, otherStudent, Map.of("scripted", false)))).isInstanceOf(ApiException.class);
        verify(records, never()).save(any());
        controller.list("SLEEP"); verify(records).findTop50ByOwnerIdAndStoryIdOrderByCreatedAtDesc(caller.userId(), "SLEEP");
    }

    @Test void liveCoverQuestionNeverReceivesThePlotAndAlwaysUsesNewVariation() {
        var registry = mock(StoryRegistryService.class); var context = mock(ActivityContextService.class);
        var ai = mock(OpenRouterClient.class); var config = mock(AppProperties.class);
        when(config.requestTimeoutMs()).thenReturn(40_000L);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
            .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "PRE_READING", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(ai.generateActivityQuestion(any(), any())).thenReturn("표지를 보고 어떤 모험이 떠올라?");
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class), config, mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        var input = new ActivityWorkController.QuestionRequest("PRE_READING", "", null, List.of(), List.of("지난 질문"));
        assertThat(controller.question("SLEEP", input).get("question")).contains("모험");
        controller.question("SLEEP", input);
        var captor = org.mockito.ArgumentCaptor.forClass(OpenRouterClient.ActivityQuestionInput.class);
        verify(ai, times(2)).generateActivityQuestion(captor.capture(), any());
        assertThat(captor.getAllValues()).allSatisfy(value -> {
            assertThat(value.facts()).isEmpty(); assertThat(value.previousQuestions()).containsExactly("지난 질문");
            assertThat(value.title()).isEqualTo("나 대신 좀 자 줘!");
        });
        assertThat(captor.getAllValues().get(0).variation()).isNotEqualTo(captor.getAllValues().get(1).variation());
        verifyNoInteractions(context);
    }
    @Test void malformedQuestionInputCannotReachTheProvider() {
        var ai = mock(OpenRouterClient.class);
        var controller = new ActivityWorkController(mock(StoryRegistryService.class), mock(ActivityContextService.class),
            mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class), mock(AppProperties.class), mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        for (var input : List.of(
            new ActivityWorkController.QuestionRequest("OTHER", "", null, List.of(), List.of()),
            new ActivityWorkController.QuestionRequest("PRE_READING", "", null, null, List.of()),
            new ActivityWorkController.QuestionRequest("PRE_READING", "", null, List.of(), List.of("가".repeat(241)))))
            assertThatThrownBy(() -> controller.question("SLEEP", input)).isInstanceOf(ApiException.class);
        verifyNoInteractions(ai);
    }

    @Test void reporterSelectionUsesPublicSpeakerIdInsteadOfInternalCastTag() {
        var registry = mock(StoryRegistryService.class); var context = mock(ActivityContextService.class);
        var ai = mock(OpenRouterClient.class); var config = mock(AppProperties.class);
        when(config.requestTimeoutMs()).thenReturn(40_000L);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
            .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "REPORTER", "SLEEP-SPK-DUDU", List.of(), List.of(), List.of(), null, null));
        when(context.facts(any())).thenReturn("등록된 대본");
        when(ai.generateActivityQuestion(any(), any())).thenReturn("두두에게 무엇을 더 알고 싶어?");
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class), config, mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        assertThat(controller.question("SLEEP", new ActivityWorkController.QuestionRequest("REPORTER", "조작된 이름", "SLEEP-SPK-DUDU", List.of(), List.of())))
            .containsEntry("question", "두두에게 무엇을 더 알고 싶어?");
        verify(ai).generateActivityQuestion(argThat(input -> input.topic().equals("두두 인터뷰") && input.facts().equals("등록된 대본")), any());
        assertThatThrownBy(() -> controller.question("SLEEP", new ActivityWorkController.QuestionRequest("REPORTER", "", "OTHER-SPK", List.of(), List.of())))
            .isInstanceOf(ApiException.class);
        verifyNoMoreInteractions(ai);
    }
}
