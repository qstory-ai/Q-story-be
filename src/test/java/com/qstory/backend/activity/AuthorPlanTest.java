package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;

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
}
