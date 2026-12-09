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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RobotHelpControllerTest {
    private final OpenRouterClient ai = mock(OpenRouterClient.class);

    private RobotHelpController controller(List<String> activities) {
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", Map.of(), false,
                null, null, null, new StoryCatalogExtras(null, List.of(), activities, List.of()));
        var registry = mock(StoryRegistryService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "ROBOT", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        var context = mock(ActivityContextService.class);
        when(context.facts(any())).thenReturn("두두는 잠을 자지 않는 로봇이다.");
        return new RobotHelpController(registry, context, mock(CurrentUserResolver.class), ai, mock(AppProperties.class));
    }

    @Test void hintsFollowTheCurrentQuestionAndNotes() {
        when(ai.generateRobotHints(any(), any())).thenReturn(List.of("별 모양 안테나가 있어", "몸이 말랑말랑해"));
        var result = controller(List.of("ROBOT")).hints("SLEEP",
                new RobotHelpController.RobotHintRequest("APPEARANCE", "네 로봇은 어떻게 생겼어?", List.of("", "밤에 불 켜 주기", ""), "6-7"));
        assertThat(result).containsEntry("hints", List.of("별 모양 안테나가 있어", "몸이 말랑말랑해"))
                .containsEntry("fallback", false).containsEntry("version", OpenRouterClient.ROBOT_HINT_VERSION);
        var input = ArgumentCaptor.forClass(OpenRouterClient.RobotHintInput.class);
        verify(ai).generateRobotHints(input.capture(), any());
        assertThat(input.getValue().notes()).containsExactly("밤에 불 켜 주기");
        assertThat(input.getValue().facts()).contains("두두");
        assertThat(input.getValue().question()).isEqualTo("네 로봇은 어떻게 생겼어?");
    }

    @Test void providerFailureFallsBackToTopicExamples() {
        when(ai.generateRobotHints(any(), any())).thenThrow(new IllegalStateException("down"));
        var result = controller(List.of("ROBOT")).hints("SLEEP", new RobotHelpController.RobotHintRequest("REASON", null, null, null));
        assertThat(result).containsEntry("hints", RobotHelpController.FALLBACK.get("REASON")).containsEntry("fallback", true);
    }

    @Test void houseStoryAsksForHouseHintsAndFallsBackToHouseExamples() {
        var content = mock(ActivityContentService.class);
        when(content.resolve("SLEEP")).thenReturn(Map.of("ROBOT", Map.of("theme", "HOUSE")));
        var controller = controller(List.of("ROBOT"));
        controller.setActivityContent(content);
        when(ai.generateRobotHints(any(), any())).thenThrow(new IllegalStateException("down"));
        var result = controller.hints("SLEEP", new RobotHelpController.RobotHintRequest("JOB", null, null, null));
        assertThat(result).containsEntry("hints", RobotHelpController.HOUSE_FALLBACK.get("JOB"));
        var input = ArgumentCaptor.forClass(OpenRouterClient.RobotHintInput.class);
        verify(ai).generateRobotHints(input.capture(), any());
        assertThat(input.getValue().theme()).isEqualTo("HOUSE");
    }

    @Test void rejectsUnknownTopicAndStoriesWithoutRobot() {
        assertThatThrownBy(() -> controller(List.of("ROBOT")).hints("SLEEP", new RobotHelpController.RobotHintRequest("COLOR", null, null, null)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> controller(List.of("REPORTER")).hints("SLEEP", new RobotHelpController.RobotHintRequest("JOB", null, null, null)))
                .isInstanceOf(ApiException.class);
        verifyNoInteractions(ai);
    }
}
