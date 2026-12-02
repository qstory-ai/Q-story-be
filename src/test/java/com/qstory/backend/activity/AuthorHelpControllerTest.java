package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.story.*;
import com.qstory.backend.story.service.StoryRegistryService;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AuthorHelpControllerTest {
    private final OpenRouterClient ai = mock(OpenRouterClient.class);

    private AuthorHelpController controller(List<String> activities) {
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", Map.of(), false,
                null, null, null, new StoryCatalogExtras(null, List.of(), activities, List.of()));
        var registry = mock(StoryRegistryService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        var context = mock(ActivityContextService.class);
        when(context.facts(any())).thenReturn("두두: 난 깃발만 찾아서 달고 올게.");
        return new AuthorHelpController(registry, context, mock(CurrentUserResolver.class), ai, mock(AppProperties.class));
    }

    @Test void candidatesFollowTheQuestionTopicAndNotes() {
        when(ai.generateAuthorHints(any(), any())).thenReturn(List.of("초콜릿 다리를 건너", "과자 집에 들어가", "사탕 비가 내려"));
        var result = controller(List.of("AUTHOR")).hints("SLEEP",
                new AuthorHelpController.AuthorHintRequest("과자 섬", "섬에 내리면 뭐가 보여?", List.of("", "양말 깃발"), "6-7"));
        assertThat(result).containsEntry("hints", List.of("초콜릿 다리를 건너", "과자 집에 들어가", "사탕 비가 내려"))
                .containsEntry("fallback", false).containsEntry("version", OpenRouterClient.AUTHOR_HINT_VERSION);
        var input = ArgumentCaptor.forClass(OpenRouterClient.AuthorHintInput.class);
        verify(ai).generateAuthorHints(input.capture(), any());
        assertThat(input.getValue().notes()).containsExactly("양말 깃발");
        assertThat(input.getValue().topic()).isEqualTo("과자 섬");
        assertThat(input.getValue().facts()).contains("두두:");
    }

    @Test void providerFailureFallsBackToThreeCandidates() {
        when(ai.generateAuthorHints(any(), any())).thenThrow(new IllegalStateException("down"));
        var result = controller(List.of("AUTHOR")).hints("SLEEP", new AuthorHelpController.AuthorHintRequest(null, null, null, null));
        assertThat(result).containsEntry("hints", AuthorHelpController.FALLBACK).containsEntry("fallback", true);
        assertThat(AuthorHelpController.FALLBACK).hasSize(3);
    }

    @Test void rejectsTooManyNotesAndStoriesWithoutAuthor() {
        assertThatThrownBy(() -> controller(List.of("AUTHOR")).hints("SLEEP",
                new AuthorHelpController.AuthorHintRequest("과자 섬", null, Collections.nCopies(9, "생각"), null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> controller(List.of("ROBOT")).hints("SLEEP", new AuthorHelpController.AuthorHintRequest(null, null, null, null)))
                .isInstanceOf(ApiException.class);
        verifyNoInteractions(ai);
    }
}
