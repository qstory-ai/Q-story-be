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
    private StoryManifest guided() {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("NARRATOR", new CastEntry("SLEEP-SPK-NARRATOR", "narrator", "이야기꾼 Q", "Sulafat", null, null, null));
        cast.put("GUIDE", new CastEntry("SLEEP-SPK-GUIDE", "guide", "큐돌이", "Fenrir", null, null, null));
        return new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", cast, false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("PRE_READING", "REPORTER", "AUTHOR", "ROBOT"), List.of()));
    }
    @Test void coverQuestionWithoutGuideFallsBackToTheChatSpeaker() {
        var registry = mock(StoryRegistryService.class); var config = mock(AppProperties.class); var ai = mock(OpenRouterClient.class);
        when(config.requestTimeoutMs()).thenReturn(40_000L);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
            .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "PRE_READING", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(ai.generateActivityQuestion(any(), any())).thenReturn("표지를 보고 어떤 모험이 떠올라?");
        var controller = new ActivityWorkController(registry, mock(ActivityContextService.class), mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class), config, mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        var input = new ActivityWorkController.QuestionRequest("PRE_READING", "", null, List.of(), List.of());
        var answer = controller.question("SLEEP", input);
        assertThat(answer.get("speakerId")).isEqualTo("SLEEP-SPK-NARRATOR");
        // 화면은 QDORI_QUESTION_V1만 받는다. 프롬프트 버전을 올려도 응답 계약은 그대로여야 한다(12-09 V2 노출로 질문이 모두 실패).
        assertThat(answer.get("version")).isEqualTo("QDORI_QUESTION_V1");
    }
    @Test void interviewGuestsExcludeNarratorAndGuideBuddy() {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("NARRATOR", new CastEntry("SLEEP-SPK-NARRATOR", "narrator", "이야기꾼 Q", "voice", null, null, null));
        cast.put("DANI", new CastEntry("SLEEP-SPK-DANI", "character", "단이", "voice", null, null, null));
        cast.put("GUIDE", new CastEntry("SLEEP-SPK-GUIDE", "guide", "큐돌이", "voice", null, null, null));
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", cast, false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("REPORTER"), List.of()));
        var registry = mock(StoryRegistryService.class); var context = mock(ActivityContextService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), mock(OpenRouterClient.class), mock(RealtimeImageService.class),
                mock(AppProperties.class), mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        assertThat(controller.context("SLEEP").get("characters")).isEqualTo(List.of(Map.of("id", "SLEEP-SPK-DANI", "name", "단이")));
        assertThat(controller.context("SLEEP").get("guideId")).isEqualTo("SLEEP-SPK-GUIDE");
        assertThatThrownBy(() -> controller.hints("SLEEP", new ActivityWorkController.HintRequest("REPORTER", "SLEEP-SPK-GUIDE", UUID.randomUUID())))
                .isInstanceOf(ApiException.class);
    }
    private ActivityWorkController controllerFor(Map<String, CastEntry> cast) {
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", cast, false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("REPORTER"), List.of()));
        var registry = mock(StoryRegistryService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        return new ActivityWorkController(registry, mock(ActivityContextService.class), mock(CurrentUserResolver.class), mock(OpenRouterClient.class), mock(RealtimeImageService.class),
                mock(AppProperties.class), mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
    }
    @Test void onlyMainCharactersCanBeInterviewed() {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("DAD", new CastEntry("SLEEP-SPK-DAD", "character", "아빠", "voice", null, null, null, false));
        cast.put("DANI", new CastEntry("SLEEP-SPK-DANI", "character", "단이", "voice", null, null, null, true));
        cast.put("DUDU", new CastEntry("SLEEP-SPK-DUDU", "character", "두두", "voice", null, null, null, true));
        var controller = controllerFor(cast);
        assertThat(controller.context("SLEEP").get("characters")).isEqualTo(List.of(
                Map.of("id", "SLEEP-SPK-DANI", "name", "단이"), Map.of("id", "SLEEP-SPK-DUDU", "name", "두두")));
        assertThatThrownBy(() -> controller.hints("SLEEP", new ActivityWorkController.HintRequest("REPORTER", "SLEEP-SPK-DAD", UUID.randomUUID())))
                .isInstanceOf(ApiException.class).hasMessageContaining("인터뷰할 친구");
    }
    @Test void reporterAnglesComeFromTheChosenGuestAndFallBackWhenAiFails() {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("DUDU", new CastEntry("SLEEP-SPK-DUDU", "character", "두두", "voice", null, null, null, true));
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", cast, false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("REPORTER"), List.of()));
        var registry = mock(StoryRegistryService.class); var ai = mock(OpenRouterClient.class); var context = mock(ActivityContextService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "REPORTER", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(context.facts(any())).thenReturn("두두: 난 깃발만 찾아서 달고 올게.");
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class),
                mock(AppProperties.class), mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        when(ai.generateReporterAngles(anyString(), anyString(), eq("두두"), any())).thenReturn(List.of("두두가 깃발을 찾은 일", "두두의 잠옷", "단이와 두두"));
        assertThat(controller.angles("SLEEP", new ActivityWorkController.AngleRequest("REPORTER", "SLEEP-SPK-DUDU")))
                .containsEntry("angles", List.of("두두가 깃발을 찾은 일", "두두의 잠옷", "단이와 두두")).containsEntry("fallback", false);
        when(ai.generateReporterAngles(anyString(), anyString(), anyString(), any())).thenThrow(new IllegalStateException("down"));
        assertThat(controller.angles("SLEEP", new ActivityWorkController.AngleRequest("REPORTER", "SLEEP-SPK-DUDU")))
                .containsEntry("angles", ActivityWorkController.fallbackAngles("두두")).containsEntry("fallback", true);
        assertThatThrownBy(() -> controller.angles("SLEEP", new ActivityWorkController.AngleRequest("AUTHOR", "SLEEP-SPK-DUDU")))
                .isInstanceOf(ApiException.class);
    }
    @Test void reporterTopicsCarryTheGuestAndFallBackPerGuestWhenAiFails() {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("DANI", new CastEntry("SLEEP-SPK-DANI", "character", "단이", "voice", null, null, null, true, "곰돌이를 구하고 싶은 친구"));
        cast.put("DUDU", new CastEntry("SLEEP-SPK-DUDU", "character", "두두", "voice", null, null, null, true));
        cast.put("GUIDE", new CastEntry("SLEEP-SPK-GUIDE", "guide", "큐돌이", "voice", null, null, null));
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", cast, false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("REPORTER"), List.of()));
        var registry = mock(StoryRegistryService.class); var ai = mock(OpenRouterClient.class); var context = mock(ActivityContextService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "REPORTER", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(context.facts(any())).thenReturn("두두: 난 깃발만 찾아서 달고 올게.");
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class),
                mock(AppProperties.class), mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        when(ai.generateReporterTopics(anyString(), anyString(), any(), any())).thenReturn(List.of(
                new OpenRouterClient.ReporterTopic("SLEEP-SPK-DUDU", "신기한 깃발의 비밀", "양말로 만든 특별한 깃발 이야기"),
                new OpenRouterClient.ReporterTopic("SLEEP-SPK-DANI", "단이의 특별한 아침", "아침에 깃발을 발견한 단이의 이야기")));
        var ok = controller.topics("SLEEP", new ActivityWorkController.TopicRequest("REPORTER"));
        assertThat(ok).containsEntry("fallback", false).containsEntry("version", OpenRouterClient.REPORTER_TOPIC_VERSION);
        assertThat(ok.get("topics")).isEqualTo(List.of(
                Map.of("guestId", "SLEEP-SPK-DUDU", "guestName", "두두", "title", "신기한 깃발의 비밀", "description", "양말로 만든 특별한 깃발 이야기"),
                Map.of("guestId", "SLEEP-SPK-DANI", "guestName", "단이", "title", "단이의 특별한 아침", "description", "아침에 깃발을 발견한 단이의 이야기")));
        when(ai.generateReporterTopics(anyString(), anyString(), any(), any())).thenThrow(new IllegalStateException("down"));
        var fallback = controller.topics("SLEEP", new ActivityWorkController.TopicRequest("REPORTER"));
        assertThat(fallback).containsEntry("fallback", true);
        assertThat(fallback.get("topics")).isEqualTo(List.of(
                Map.of("guestId", "SLEEP-SPK-DANI", "guestName", "단이", "title", "단이의 이야기", "description", "곰돌이를 구하고 싶은 친구"),
                Map.of("guestId", "SLEEP-SPK-DUDU", "guestName", "두두", "title", "두두의 이야기", "description", "두두에게 그때 이야기를 들어 보자")));
        assertThatThrownBy(() -> controller.topics("SLEEP", new ActivityWorkController.TopicRequest("AUTHOR"))).isInstanceOf(ApiException.class);
    }
    @Test void curatedReporterTopicsWinOverAiAndCarryArtAndOpening() {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("DANI", new CastEntry("SLEEP-SPK-DANI", "character", "단이", "voice", null, null, null, true));
        cast.put("DUDU", new CastEntry("SLEEP-SPK-DUDU", "character", "두두", "voice", null, null, null, true));
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", cast, false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("REPORTER"), List.of()));
        var registry = mock(StoryRegistryService.class); var ai = mock(OpenRouterClient.class); var context = mock(ActivityContextService.class);
        var content = mock(ActivityContentService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "REPORTER", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(context.assetUrl("SLEEP", "p29")).thenReturn("https://cdn/p29.webp");
        when(content.resolve("SLEEP")).thenReturn(Map.of("REPORTER", Map.of("topics", List.of(
                Map.of("guestId", "SLEEP-SPK-DUDU", "icon", "⚑", "title", "신기한 깃발의 비밀", "description", "양말로 만들어진 특별한 깃발 이야기",
                        "art", "p29", "opening", "내가 양말로 깃발을 만들었잖아?"),
                Map.of("guestId", "SLEEP-SPK-DAD", "title", "아빠 이야기"),
                Map.of("guestId", "SLEEP-SPK-DANI", "title", "단이에게 찾아온 특별한 아침", "art", "p99")))));
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class),
                mock(AppProperties.class), mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class),
                content, null);
        var result = controller.topics("SLEEP", new ActivityWorkController.TopicRequest("REPORTER"));
        assertThat(result).containsEntry("fallback", false).containsEntry("version", "REPORTER_TOPIC_CURATED_V1");
        assertThat(result.get("topics")).isEqualTo(List.of(
                Map.of("guestId", "SLEEP-SPK-DUDU", "guestName", "두두", "title", "신기한 깃발의 비밀", "description", "양말로 만들어진 특별한 깃발 이야기",
                        "icon", "⚑", "opening", "내가 양말로 깃발을 만들었잖아?", "imageUrl", "https://cdn/p29.webp"),
                Map.of("guestId", "SLEEP-SPK-DANI", "guestName", "단이", "title", "단이에게 찾아온 특별한 아침", "description", "")));
        verify(ai, never()).generateReporterTopics(anyString(), anyString(), any(), any());
        assertThat(controller.reporterReferences(manifest, "SLEEP-SPK-DUDU")).containsExactly("https://cdn/p29.webp");
    }
    @Test void characterCardCarriesTheCastIntroOnlyWhenPresent() {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("DANI", new CastEntry("SLEEP-SPK-DANI", "character", "단이", "voice", null, null, null, true, "곰돌이를 구하고 싶은 친구"));
        cast.put("DUDU", new CastEntry("SLEEP-SPK-DUDU", "character", "두두", "voice", null, null, null, true));
        assertThat(controllerFor(cast).context("SLEEP").get("characters")).isEqualTo(List.of(
                Map.of("id", "SLEEP-SPK-DANI", "name", "단이", "intro", "곰돌이를 구하고 싶은 친구"),
                Map.of("id", "SLEEP-SPK-DUDU", "name", "두두")));
    }
    private ActivityWorkController summaryController(OpenRouterClient ai) {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("DUDU", new CastEntry("SLEEP-SPK-DUDU", "character", "두두", "voice", null, null, null, true));
        cast.put("GUIDE", new CastEntry("SLEEP-SPK-GUIDE", "guide", "큐돌이", "voice", null, null, null));
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1", cast, false,
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of("REPORTER"), List.of()));
        var registry = mock(StoryRegistryService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        return new ActivityWorkController(registry, mock(ActivityContextService.class), mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class),
                mock(AppProperties.class), mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
    }
    @Test void noteSummaryUsesTheGuestNameAndFallsBackToTheRawAnswer() {
        var ai = mock(OpenRouterClient.class);
        when(ai.summarizeReporterText(eq(OpenRouterClient.ReporterSummaryKind.NOTE), eq("나 대신 좀 자 줘!"), eq("두두"),
                eq("그 양말은 누구 거야?"), eq("단이가 제일 아끼는 노란 양말이야!"), any())).thenReturn("단이가 아끼는 노란 양말이다");
        var controller = summaryController(ai);
        assertThat(controller.summaries("SLEEP", new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", "NOTE",
                "그 양말은 누구 거야?", " 단이가 제일 아끼는 노란 양말이야! ", null)))
                .containsEntry("summary", "단이가 아끼는 노란 양말이다").containsEntry("summarized", true)
                .containsEntry("version", OpenRouterClient.REPORTER_SUMMARY_VERSION);
        when(ai.summarizeReporterText(any(), anyString(), anyString(), any(), anyString(), any())).thenThrow(new IllegalStateException("timeout"));
        assertThat(controller.summaries("SLEEP", new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", "NOTE",
                "그 양말은 누구 거야?", "노란 양말이야", null)))
                .containsEntry("summary", "노란 양말이야").containsEntry("summarized", false);
        assertThat(controller.summaries("SLEEP", new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", "THOUGHT",
                null, "장갑을 끼우면 좋겠어", null)))
                .containsEntry("summary", "").containsEntry("summarized", false);
    }
    /** 파일럿 12-16: 생각 대신 옆 어른에게 한 부탁이면 모델이 빈 글을 준다. 화면이 다시 묻도록 offTopic을 켠다. */
    @Test void thoughtThatIsNotAThoughtIsMarkedOffTopic() {
        var ai = mock(OpenRouterClient.class);
        when(ai.summarizeReporterText(eq(OpenRouterClient.ReporterSummaryKind.THOUGHT), anyString(), anyString(), any(),
                eq("아까. 로봇이 되는 방법 알려주라고 말했어. 아니, 그거 말고."), any())).thenReturn("");
        when(ai.summarizeReporterText(eq(OpenRouterClient.ReporterSummaryKind.THOUGHT), anyString(), anyString(), any(),
                eq("두두도 잠이 필요해"), any())).thenReturn("아까 두두도 잠이 필요하다고 했지?");
        var controller = summaryController(ai);
        assertThat(controller.summaries("SLEEP", new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", "THOUGHT",
                null, "아까. 로봇이 되는 방법 알려주라고 말했어. 아니, 그거 말고.", null)))
                .containsEntry("summary", "").containsEntry("summarized", true).containsEntry("offTopic", true);
        assertThat(controller.summaries("SLEEP", new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", "THOUGHT",
                null, "두두도 잠이 필요해", null)))
                .containsEntry("summary", "아까 두두도 잠이 필요하다고 했지?").containsEntry("offTopic", false);
    }
    @Test void malformedSummaryInputNeverReachesTheProvider() {
        var ai = mock(OpenRouterClient.class);
        var controller = summaryController(ai);
        for (var input : List.of(
                new ActivityWorkController.SummaryRequest("AUTHOR", "SLEEP-SPK-DUDU", "NOTE", "q", "a", null),
                new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", "OTHER", "q", "a", null),
                new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", null, "q", "a", null),
                new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", "NOTE", "q", " ", null),
                new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-DUDU", "NOTE", "q", "가".repeat(1001), null),
                new ActivityWorkController.SummaryRequest("REPORTER", "SLEEP-SPK-GUIDE", "NOTE", "q", "a", null)))
            assertThatThrownBy(() -> controller.summaries("SLEEP", input)).isInstanceOf(ApiException.class);
        org.mockito.Mockito.verifyNoInteractions(ai);
    }
    @Test void storyWithoutMainCharacterFallsBackToEveryCharacter() {
        var cast = new LinkedHashMap<String, CastEntry>();
        cast.put("DAD", new CastEntry("SLEEP-SPK-DAD", "character", "아빠", "voice", null, null, null));
        cast.put("DANI", new CastEntry("SLEEP-SPK-DANI", "character", "단이", "voice", null, null, null));
        assertThat(controllerFor(cast).context("SLEEP").get("characters")).isEqualTo(List.of(
                Map.of("id", "SLEEP-SPK-DAD", "name", "아빠"), Map.of("id", "SLEEP-SPK-DANI", "name", "단이")));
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
    @Test void questionInvitesAreOnlyTheInBookInviteLines() throws Exception {
        var assembly = mock(StoryContentAssemblyService.class);
        when(assembly.get("SLEEP")).thenReturn((com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree("""
          {"generatedContent":{"scenes":[
            {"id":"SLEEP-F01","segments":[{"role":"NARRATION","text":"단이는 잠이 들었어요."},
              {"role":"QUESTION_INVITE:SLEEP-Q1","text":"“네가 배를 만든다면 깃발은 뭘로 만들래?”"}]},
            {"id":"SLEEP-F02","segments":[{"role":"QUESTION_INVITE:SLEEP-Q2","text":"  "}]}]}}
          """));
        assertThat(new ActivityContextService(assembly).questionInvites("SLEEP")).containsExactly("네가 배를 만든다면 깃발은 뭘로 만들래?");
        assertThat(new ActivityContextService(assembly).questionInvites("NONE")).isEmpty();
    }
    @Test void factsContainOnlyTheSelectedBooksRegisteredNarration() throws Exception {
        var assembly = mock(StoryContentAssemblyService.class);
        when(assembly.get("SLEEP")).thenReturn((com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree("""
          {"generatedContent":{"scenes":[{"id":"SLEEP-F01","title":"잠자는 단이","segments":[
           {"kind":"utterance","speakerId":"SLEEP-SPK-DUDU","text":"나는 잠을 자지 않아."},
           {"kind":"visual","assetId":"room"}]}]}}
          """));
        var service = new ActivityContextService(assembly);
        assertThat(service.facts(story())).contains("두두: 나는 잠을 자지 않아.").doesNotContain("assetId");
        var scene = new java.util.HashMap<String, String>();
        scene.put("id", "SLEEP-F01"); scene.put("title", "잠자는 단이"); scene.put("imageUrl", null);
        assertThat(service.scenes("SLEEP")).containsExactly(scene);
    }
    @Test void factsNameWhoSpeaksEachLineAndSkipBookQuestions() throws Exception {
        var assembly = mock(StoryContentAssemblyService.class);
        when(assembly.get("SLEEP")).thenReturn((com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree("""
          {"generatedContent":{"scenes":[{"id":"SLEEP-F04","title":"비밀 부탁","segments":[
           {"kind":"utterance","role":"FIXED","speaker":"NARRATOR","text":"단이는 두두에게 잠옷을 입혔어."},
           {"kind":"utterance","role":"DIALOGUE","speaker":"DUDU","text":"난 깃발만 찾아서 달고 올게."},
           {"kind":"utterance","role":"QUESTION_INVITE:SLEEP-Q1","speaker":"GUIDE","text":"너도 더 놀고 싶었던 적 있어?"}]}]}}
          """));
        String facts = new ActivityContextService(assembly).facts(story());
        assertThat(facts).contains("[장면] 비밀 부탁", "해설: 단이는 두두에게 잠옷을 입혔어.", "두두: 난 깃발만 찾아서 달고 올게.")
                .doesNotContain("더 놀고 싶었던", "\n: ");
    }
    @Test void sceneImageIsTheLastRegisteredArtOfTheSceneAndEndingUsesTheLastScene() throws Exception {
        var assembly = mock(StoryContentAssemblyService.class);
        when(assembly.get("SLEEP")).thenReturn((com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree("""
          {"generatedContent":{"scenes":[
            {"id":"SLEEP-F01","title":"잠자는 단이","visuals":[{"assetId":"p01"},{"assetId":"p02"}]},
            {"id":"SLEEP-F12","title":"드르렁","visuals":[{"assetId":"f12-next-island"},{"assetId":"missing"}]}]},
           "packageData":{"assets":[{"slug":"p01","category":"SCENE_ART","url":"https://cdn/p01.webp"},
            {"slug":"p02","category":"SCENE_ART","url":"https://cdn/p02.webp"},
            {"slug":"f12-next-island","category":"SCENE_ART","url":"https://cdn/f12.webp"}]}}
          """));
        var service = new ActivityContextService(assembly);
        assertThat(service.scenes("SLEEP")).extracting(item -> item.get("imageUrl"))
                .containsExactly("https://cdn/p02.webp", "https://cdn/f12.webp");
        assertThat(service.sceneImageUrl("SLEEP", "SLEEP-F01")).isEqualTo("https://cdn/p02.webp");
        assertThat(service.sceneImageUrl("SLEEP", "ENDING")).isEqualTo("https://cdn/f12.webp");
        assertThat(service.sceneImageUrl("SLEEP", "OTHER")).isNull();
        assertThat(service.sceneImageUrl("SLEEP", null)).isNull();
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
        when(ai.generateAuthorBook(anyString(), eq("실제 책 대본"), isNull(), eq(List.of("초록 날개로 달에 갔어")), isNull(), any()))
                .thenReturn(new OpenRouterClient.AuthorBook("달 여행", List.of(
                        new OpenRouterClient.AuthorPanel(null, "로봇이 잠자리에 들었어."),
                        new OpenRouterClient.AuthorPanel(0, "초록 날개로 달에 갔어.")), "A green winged robot on the moon"));
        var result = controller.generate("SLEEP", new ActivityWorkController.WorkRequest("AUTHOR", List.of("초록 날개로 달에 갔어"), UUID.randomUUID()));
        assertThat(result.get("body")).isEqualTo("로봇이 잠자리에 들었어.\n\n초록 날개로 달에 갔어.");
        @SuppressWarnings("unchecked") var panels = (List<Map<String, Object>>) result.get("panels");
        assertThat(panels).hasSize(2);
        assertThat(panels.get(0).get("turn")).isNull();
        assertThat(panels.get(1)).containsEntry("turn", 0).containsEntry("text", "초록 날개로 달에 갔어.");
        verify(ai, never()).generateActivityWork(anyString(), anyString(), anyString(), anyList(), any());
        assertThat(result.get("imageJobId")).isNull();
        verify(images, never()).generateAsync(any(), anyString(), anyList());
        verify(images, never()).generateAsync(any(), any(java.util.function.Supplier.class), anyList(), any());
    }
    @SuppressWarnings("unchecked")
    @Test void robotPictureStartsBeforeTheWorkTextWithItsOwnShortPrompt() throws Exception {
        var registry = mock(StoryRegistryService.class); var context = mock(ActivityContextService.class);
        var ai = mock(OpenRouterClient.class); var images = mock(RealtimeImageService.class);
        var config = mock(AppProperties.class);
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), ai, images, config, mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "ROBOT", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(context.facts(any())).thenReturn("대본"); when(config.requestTimeoutMs()).thenReturn(40_000L);
        UUID jobId = UUID.randomUUID();
        var job = com.qstory.backend.realtimeimage.entity.RealtimeImage.builder().id(jobId).build();
        when(images.reserve(any(), eq("SLEEP"), eq("ACTIVITY-ROBOT"), any())).thenReturn(job);
        when(ai.generateActivityImagePrompt(eq("ROBOT"), anyString(), eq(List.of("바퀴 달린 로봇")), any())).thenReturn("A robot on wheels");
        when(ai.generateActivityWork(eq("ROBOT"), anyString(), anyString(), anyList(), any()))
                .thenReturn(mapper.readTree("{\"title\":\"로봇\",\"body\":\"바퀴로 굴러가요.\",\"imagePrompt\":\"unused\"}"));

        var result = controller.generate("SLEEP", new ActivityWorkController.WorkRequest("ROBOT", List.of("바퀴 달린 로봇"), UUID.randomUUID()));

        assertThat(result.get("imageJobId")).isEqualTo(jobId.toString());
        var order = inOrder(images, ai);
        var prompt = org.mockito.ArgumentCaptor.forClass(java.util.function.Supplier.class);
        order.verify(images).generateAsync(eq(job), prompt.capture(), eq(List.of()), any());
        order.verify(ai).generateActivityWork(eq("ROBOT"), anyString(), anyString(), anyList(), any());
        assertThat((String) prompt.getValue().get())
                .startsWith("Create one original robot illustration for Q-Story")
                .contains("hand-drawn 2D picture-book").endsWith("A robot on wheels")
                .doesNotContain("unused");
    }
    @Test void authorWorkReusesTheTurnPicturesInsteadOfDrawingAgain() throws Exception {
        var registry = mock(StoryRegistryService.class); var context = mock(ActivityContextService.class);
        var ai = mock(OpenRouterClient.class); var images = mock(RealtimeImageService.class);
        var config = mock(AppProperties.class);
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), ai, images, config, mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(story(), "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(context.facts(any())).thenReturn("대본"); when(config.requestTimeoutMs()).thenReturn(40_000L);
        when(ai.generateAuthorBook(anyString(), anyString(), any(), anyList(), any(), any()))
                .thenReturn(new OpenRouterClient.AuthorBook("빨래섬", List.of(new OpenRouterClient.AuthorPanel(0, "빨래섬에 갔어.")), "laundry island"));
        UUID session = UUID.randomUUID();
        var last = com.qstory.backend.realtimeimage.entity.RealtimeImage.builder().imageUrl("https://cdn/turn-2.jpg").build();
        when(images.countActive(session, RealtimeImageService.AUTHOR_TURN_ANCHOR)).thenReturn(2L);
        when(images.latestReady(session, RealtimeImageService.AUTHOR_TURN_ANCHOR)).thenReturn(java.util.Optional.of(last));
        var result = controller.generate("SLEEP", new ActivityWorkController.WorkRequest("AUTHOR", List.of("빨래섬에 가요"), session));
        assertThat(result.get("imageUrl")).isEqualTo("https://cdn/turn-2.jpg");
        assertThat(result.get("imageJobId")).isNull();
        verify(images, never()).reserve(any(), any(), any(), any());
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

    @Test void authorQuestionIsAlsoReadInTheGuideVoice() {
        var registry = mock(StoryRegistryService.class); var config = mock(AppProperties.class); var ai = mock(OpenRouterClient.class);
        when(config.requestTimeoutMs()).thenReturn(40_000L);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
            .thenReturn(new StoryRegistryService.ResolvedCompanionContext(guided(), "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(ai.generateActivityQuestion(any(), any())).thenReturn("두두의 쇠 발은 어떻게 생겼을까?");
        var controller = new ActivityWorkController(registry, mock(ActivityContextService.class), mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class), config, mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        var input = new ActivityWorkController.QuestionRequest("AUTHOR", "이어지는 이야기", "ENDING", List.of(), List.of());
        // 후속 활동 질문도 큐돌이가 한다. 화면이 안내자(guide) 목소리로 읽는다.
        assertThat(controller.question("SLEEP", input).get("speakerId")).isEqualTo("SLEEP-SPK-GUIDE");
    }

    @Test void liveCoverQuestionNeverReceivesThePlotAndAlwaysUsesNewVariation() {
        var registry = mock(StoryRegistryService.class); var context = mock(ActivityContextService.class);
        var ai = mock(OpenRouterClient.class); var config = mock(AppProperties.class);
        when(config.requestTimeoutMs()).thenReturn(40_000L);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
            .thenReturn(new StoryRegistryService.ResolvedCompanionContext(guided(), "PRE_READING", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(ai.generateActivityQuestion(any(), any())).thenReturn("표지를 보고 어떤 모험이 떠올라?");
        when(context.questionInvites("SLEEP")).thenReturn(List.of("만약 네가 배를 만든다면 어떤 걸로 깃발을 만들고 싶어?"));
        var controller = new ActivityWorkController(registry, context, mock(CurrentUserResolver.class), ai, mock(RealtimeImageService.class), config, mock(ConversationRecordService.class), mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class));
        var input = new ActivityWorkController.QuestionRequest("PRE_READING", "", null, List.of(), List.of("지난 질문"));
        var first = controller.question("SLEEP", input);
        assertThat(first.get("question")).contains("모험");
        // 질문과 답은 큐돌이(안내자 guide) 목소리로 읽는다. 대화 기본 화자인 내레이터가 아니다.
        assertThat(first.get("speakerId")).isEqualTo("SLEEP-SPK-GUIDE");
        controller.question("SLEEP", input);
        var captor = org.mockito.ArgumentCaptor.forClass(OpenRouterClient.ActivityQuestionInput.class);
        verify(ai, times(2)).generateActivityQuestion(captor.capture(), any());
        assertThat(captor.getAllValues()).allSatisfy(value -> {
            assertThat(value.facts()).isEmpty(); assertThat(value.previousQuestions()).containsExactly("지난 질문");
            assertThat(value.title()).isEqualTo("나 대신 좀 자 줘!");
            // 책 속 질문 초대만 "겹치지 말 것"으로 넘긴다. 줄거리(facts)는 여전히 받지 않는다.
            assertThat(value.bookQuestions()).containsExactly("만약 네가 배를 만든다면 어떤 걸로 깃발을 만들고 싶어?");
        });
        assertThat(captor.getAllValues().get(0).variation()).isNotEqualTo(captor.getAllValues().get(1).variation());
        verify(context, never()).facts(any());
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

    @Test
    @SuppressWarnings("unchecked")
    void curatedTopicKeepsBothGuestsOfASiblingCardAndDropsGuestsWhoCannotBeInterviewed() {
        var content = mock(ActivityContentService.class);
        var topics = List.of(
                Map.of("key", "hg-witch", "guestId", "HG-SPK-WITCH", "title", "마녀와 과자집의 비밀", "description", "왜 과자집에?"),
                Map.of("key", "hg-siblings", "guestIds", List.of("HG-SPK-HANSEL", "HG-SPK-GRETEL", "HG-SPK-STEPMOTHER"),
                        "guestName", "헨젤과 그레텔", "title", "헨젤과 그레텔의 진짜 마음", "description", "두 친구 생각"),
                Map.of("guestId", "HG-SPK-STEPMOTHER", "title", "인터뷰할 수 없는 인물"));
        when(content.resolve("HG")).thenReturn(Map.of("REPORTER", Map.of("topics", topics)));
        var controller = new ActivityWorkController(mock(StoryRegistryService.class), mock(ActivityContextService.class), mock(CurrentUserResolver.class),
                mock(OpenRouterClient.class), mock(RealtimeImageService.class), mock(AppProperties.class), mock(ConversationRecordService.class),
                mock(ActivityRecordReader.class), mock(ActivityWorkRecordRepository.class), content, null);
        var guests = List.of(new OpenRouterClient.ReporterGuest("HG-SPK-WITCH", "마녀", null),
                new OpenRouterClient.ReporterGuest("HG-SPK-HANSEL", "헨젤", "돌과 빵으로 길을 표시한 오빠"),
                new OpenRouterClient.ReporterGuest("HG-SPK-GRETEL", "그레텔", "두 열쇠로 오빠를 구한 동생"));

        var cards = controller.curatedTopics("HG", guests);

        assertThat(cards).hasSize(2);
        assertThat(cards.get(0)).containsEntry("guestId", "HG-SPK-WITCH").containsEntry("guestName", "마녀").containsEntry("key", "hg-witch").doesNotContainKey("guests");
        assertThat(cards.get(1)).containsEntry("guestId", "HG-SPK-HANSEL").containsEntry("guestName", "헨젤과 그레텔");
        assertThat((List<Object>) cards.get(1).get("guests")).containsExactly(
                Map.of("id", "HG-SPK-HANSEL", "name", "헨젤", "intro", "돌과 빵으로 길을 표시한 오빠"),
                Map.of("id", "HG-SPK-GRETEL", "name", "그레텔", "intro", "두 열쇠로 오빠를 구한 동생"));
    }
}
