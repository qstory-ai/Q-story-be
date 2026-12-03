package com.qstory.backend.companionchat.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.companionchat.repository.CompanionChatTurnRepository;
import com.qstory.backend.companionchat.service.CompanionChatPipelineService;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.conversationrecord.util.ConversationAttributionParser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.story.StoryCatalogExtras;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.service.StoryRegistryService;
import com.qstory.backend.story.service.StoryRegistryService.ResolvedCompanionContext;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class PreReadingChatControllerTest {
    private final StoryRegistryService registry = mock(StoryRegistryService.class);
    private final CompanionChatPipelineService pipeline = mock(CompanionChatPipelineService.class);
    private final AppProperties config = mock(AppProperties.class, RETURNS_DEEP_STUBS);
    private final CompanionChatController controller = new CompanionChatController(
            config, new ObjectMapper(), registry, pipeline, mock(CompanionChatTurnRepository.class),
            mock(CurrentUserResolver.class), mock(ConversationAttributionParser.class), mock(com.qstory.backend.activity.ActivityContextService.class));

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setContentType("application/json");
        request.setContent("""
                {"activity":"PRE_READING","storyId":"SLEEP","sceneId":"SLEEP-F12",
                 "speakerId":"SLEEP-SPK-DUDU","conversationId":"1a1a1a1a-1111-4111-8111-111111111111",
                 "transcript":"로봇도 잠을 자?","coverImageUrl":"https://untrusted.test/other.jpg"}
                """.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    private void story(List<String> activities) {
        StoryManifest story = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL",
                "p1", "r1", "n1", Map.of(), "c1", Map.of("GUIDE", new com.qstory.backend.story.CastEntry(
                        "SLEEP-SPK-GUIDE", "guide", "큐돌이", "Fenrir", null, null, null)), false,
                "https://example.test/real-cover.webp", null, null,
                new StoryCatalogExtras(null, List.of(), activities, List.of()));
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new ResolvedCompanionContext(story, "PRE-READING", "SLEEP-SPK-NARRATOR",
                        List.of("SLEEP-SPK-NARRATOR"), List.of(), List.of(), null, null));
    }

    @Test
    void preReadingUsesCanonicalActivitySceneAndNeverARequestedStoryCharacter() throws Exception {
        story(List.of("PRE_READING"));
        when(config.requestTimeoutMs()).thenReturn(40_000L);
        when(pipeline.respond(any(), any(), anyString(), any(), isNull(), anyBoolean(), any(), isNull()))
                .thenReturn(Map.of("ok", true, "activity", "PRE_READING", "responseText", "함께 생각해 보자."));
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.sendMessage(request(), response);
        verify(registry).resolveCompanionChatContext("SLEEP", "PRE-READING", null, null);
        // 서버가 직접 음성을 붙이는 요청도 내레이터/요청된 두두가 아니라 큐돌이로 합성한다.
        verify(pipeline).respond(argThat(context -> context.primarySpeakerId().equals("SLEEP-SPK-GUIDE")
                        && context.allowedSpeakerIds().equals(List.of("SLEEP-SPK-GUIDE"))),
                any(), anyString(), any(), isNull(), eq(false), any(), isNull());
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("PRE_READING");
        verify(registry, never()).inviteAnchor(any(), anyString(), anyString());
    }

    @Test
    void disabledActivityDoesNotCallTheModel() {
        story(List.of());
        assertThatThrownBy(() -> controller.sendMessage(request(), new MockHttpServletResponse())).isInstanceOf(ApiException.class);
        verifyNoInteractions(pipeline);
    }

    @Test
    void activitySceneIsAlsoAValidBatchTranscriptionContext() {
        var body = new ObjectMapper().valueToTree(Map.of(
                "storyId", "SLEEP", "sceneId", com.qstory.backend.companionchat.DialogueInput.PRE_READING_SCENE_ID));
        var input = com.qstory.backend.companionchat.CompanionAudioRequest.fromBody(body, "audio/webm;codecs=opus");
        assertThat(input.sceneId()).isEqualTo("PRE-READING");
    }
}
