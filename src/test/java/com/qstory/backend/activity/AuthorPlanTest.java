package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.playsession.service.PlaySessionService;
import com.qstory.backend.story.StoryCatalogExtras;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.service.StoryRegistryService;

import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuthorPlanTest {
    private static Map<String, Object> turn(String sceneId, String role, String text, String event, String entryMode, String label) {
        Map<String, Object> turn = new HashMap<>();
        turn.put("sceneId", sceneId); turn.put("role", role); turn.put("text", text);
        turn.put("event", event); turn.put("entryMode", entryMode); turn.put("suggestionLabel", label);
        return turn;
    }

    @Test void momentsKeepChildWordsAndChosenActionsOnly() {
        var moments = AuthorPlanController.moments(List.of(
                turn("S1", "AI", "안녕 나는 큐도리", null, null, null),
                turn("S1", "CHILD", "로봇이 왜 잠을 안 자?", null, "VOICE", null),
                turn("S2", "CHILD", "도와줘", null, "HELP", null),
                turn("S2", "CHILD", "응", null, "TEXT", null),
                turn("S3", "CHILD", "", "ACTION_CONFIRMED", "TAP", "이불 덮어 주기")));
        assertThat(moments).extracting(OpenRouterClient.AuthorMoment::sceneId).containsExactly("S1", "S3");
        assertThat(moments).extracting(OpenRouterClient.AuthorMoment::text)
                .containsExactly("아이 말: 로봇이 왜 잠을 안 자?", "고른 행동: 이불 덮어 주기");
    }

    @Test void momentsKeepOnlyTheMostRecentOnes() {
        var turns = new java.util.ArrayList<Map<String, Object>>();
        for (int i = 0; i < 30; i++) turns.add(turn("S", "CHILD", "말" + i, null, "TEXT", null));
        var moments = AuthorPlanController.moments(turns);
        assertThat(moments).hasSize(AuthorPlanController.MAX_MOMENTS);
        assertThat(moments.get(0).text()).isEqualTo("아이 말: 말6");
    }

    @Test void unknownSceneFallsBackToEndingAndFallbackStartsAfterTheEnd() {
        List<Map<String, String>> scenes = List.of(Map.of("id", "S1", "title", "잠 못 드는 밤"));
        assertThat(AuthorPlanController.knownScene("S1", scenes)).isEqualTo("S1");
        assertThat(AuthorPlanController.knownScene("NOPE", scenes)).isEqualTo("ENDING");
        assertThat(AuthorPlanController.knownScene(null, scenes)).isEqualTo("ENDING");
        var plan = AuthorPlanController.fallback("잠자는 로봇");
        assertThat(plan.sceneId()).isEqualTo("ENDING");
        assertThat(plan.recap()).contains("「잠자는 로봇」");
    }

    @Test void recapShortensTheChildWordsAndReturnsBlanksWhenAiFails() {
        var manifest = new StoryManifest("SLEEP", "sleep", "나 대신 좀 자 줘!", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1",
                new java.util.LinkedHashMap<>(), false, null, null, null, new StoryCatalogExtras(null, List.of(), List.of("AUTHOR"), List.of()));
        var registry = mock(StoryRegistryService.class); var ai = mock(OpenRouterClient.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "AUTHOR", "SLEEP-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        var controller = new AuthorPlanController(registry, mock(ActivityContextService.class), mock(CurrentUserResolver.class), ai,
                mock(PlaySessionService.class), mock(AppProperties.class));
        var input = new AuthorPlanController.RecapRequest("기둥 위에 장갑을 끼우면 돼!", "과자 섬", "쿠키 배를 타고 초콜릿 강을 건널래");
        when(ai.generateAuthorRecap(anyString(), anyString(), anyString(), anyString(), any()))
                .thenReturn(new OpenRouterClient.AuthorRecap("노란 장갑 깃발", "쿠키 배 타고 초콜릿 강 건너기", "장갑 깃발을 달고 과자 섬에서 초콜릿 강을 건너는 이야기구나!"));
        assertThat(controller.recap("SLEEP", input)).containsEntry("sceneOne", "노란 장갑 깃발").containsEntry("summarized", true)
                .containsEntry("version", OpenRouterClient.AUTHOR_RECAP_VERSION);
        when(ai.generateAuthorRecap(anyString(), anyString(), anyString(), anyString(), any())).thenThrow(new IllegalStateException("down"));
        assertThat(controller.recap("SLEEP", input)).containsEntry("sceneOne", "").containsEntry("line", "").containsEntry("summarized", false);
        assertThatThrownBy(() -> controller.recap("SLEEP", new AuthorPlanController.RecapRequest(" ", "과자 섬", "말")))
                .isInstanceOf(ApiException.class);
    }

    @Test void bookFixedSceneOneIsUsedEvenWithoutReadingRecord() {
        // HG는 기획서대로 장면 1을 2장(빵 조각) 장면에 붙인다. 읽기 기록이 없어도 마지막 장면(ENDING)으로 가면 안 된다.
        var manifest = new StoryManifest("HG", "hg", "헨젤과 그레텔", "v1", "INTERNAL", "p1", "r1", "n1", Map.of(), "c1",
                new java.util.LinkedHashMap<>(), false, null, null, null, new StoryCatalogExtras(null, List.of(), List.of("AUTHOR"), List.of()));
        var registry = mock(StoryRegistryService.class); var ai = mock(OpenRouterClient.class);
        var context = mock(ActivityContextService.class); var content = mock(ActivityContentService.class);
        when(registry.resolveCompanionChatContext(anyString(), anyString(), isNull(), isNull()))
                .thenReturn(new StoryRegistryService.ResolvedCompanionContext(manifest, "AUTHOR", "HG-SPK-NARRATOR", List.of(), List.of(), List.of(), null, null));
        when(context.scenes("HG")).thenReturn(List.of(
                Map.of("id", "HG-F01", "title", "숲에 남겨진 남매"), Map.of("id", "HG-F02", "title", "사라진 빵 조각"),
                Map.of("id", "HG-F07", "title", "집 앞에서")));
        when(content.resolve("HG")).thenReturn(Map.of("AUTHOR", Map.of("sceneOneId", "HG-F02",
                "sceneOneRecap", "빵 조각 장면 기억나?", "sceneOneQuestion", "무엇으로 길을 표시할까?")));
        var controller = new AuthorPlanController(registry, context, mock(CurrentUserResolver.class), ai,
                mock(PlaySessionService.class), mock(AppProperties.class), content);
        var result = controller.plan("HG", null);
        assertThat(result).containsEntry("sceneId", "HG-F02").containsEntry("sceneTitle", "사라진 빵 조각")
                .containsEntry("recap", "빵 조각 장면 기억나?").containsEntry("question", "무엇으로 길을 표시할까?")
                .containsEntry("fromReading", false);
    }

    @Test void fixedSceneMustExistInTheBook() {
        List<Map<String, String>> scenes = List.of(Map.of("id", "HG-F02", "title", "사라진 빵 조각"));
        assertThat(AuthorPlanController.fixedScene(Map.of("AUTHOR", Map.of("sceneOneId", "HG-F02")), scenes)).isEqualTo("HG-F02");
        assertThat(AuthorPlanController.fixedScene(Map.of("AUTHOR", Map.of("sceneOneId", "NOPE")), scenes)).isNull();
        assertThat(AuthorPlanController.fixedScene(Map.of(), scenes)).isNull();
        assertThat(AuthorPlanController.copyText(Map.of("AUTHOR", Map.of("bookGuide", "  ")), "bookGuide")).isNull();
        var plan = AuthorPlanController.fixedFallback("헨젤과 그레텔", "HG-F02", Map.of());
        assertThat(plan.sceneId()).isEqualTo("HG-F02");
        assertThat(plan.recap()).contains("「헨젤과 그레텔」");
    }
}
