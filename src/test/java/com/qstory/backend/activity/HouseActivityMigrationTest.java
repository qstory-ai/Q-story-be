package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.realtimeimage.service.RealtimeImagePrompts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 152 마이그레이션(헨젤과 그레텔 나만의 집 짓기)의 JSON이 화면과 AI가 읽는 모양인지 확인한다.
 * 단위 테스트는 Flyway를 돌리지 않으므로 SQL의 JSON 덩어리를 직접 읽는다.
 */
class HouseActivityMigrationTest {
    private static final Path SQL = Path.of("src/main/resources/db/schema/152-hg-house-activity.sql");
    private final ObjectMapper mapper = new ObjectMapper();

    private List<Map<String, Object>> blocks() throws Exception {
        var matcher = Pattern.compile("[$]json[$](.*?)[$]json[$]", Pattern.DOTALL).matcher(Files.readString(SQL));
        List<Map<String, Object>> found = new ArrayList<>();
        while (matcher.find()) found.add(mapper.readValue(matcher.group(1), new TypeReference<Map<String, Object>>() {}));
        return found;
    }

    private static ActivityContent row(String activity, String storyId, Map<String, Object> content) {
        var row = new ActivityContent();
        row.setActivity(activity); row.setStoryId(storyId); row.setContent(content);
        return row;
    }

    @SuppressWarnings("unchecked")
    @Test void robotRowTurnsTheActivityIntoHouseBuilding() throws Exception {
        var robot = blocks().get(0);
        assertThat(robot.get("theme")).isEqualTo("HOUSE");
        // 화면의 질문 칸과 만드는 중 단계 칸 수가 정해져 있어 기본 문구와 길이가 같아야 서버 문구가 얹힌다.
        assertThat((List<Map<String, Object>>) robot.get("questions")).hasSize(3).allSatisfy(question ->
                assertThat(question).containsOnlyKeys("ask", "stepLabel", "noteQuestion"));
        assertThat((List<String>) robot.get("generatingSteps")).hasSize(3);
        assertThat(robot.get("madeTitle")).isEqualTo("완성된 집을 확인해요");
        assertThat(robot.get("blueprintBrand")).isEqualTo("MY DREAM HOUSE");
        assertThat(robot.get("reasonRow")).isEqualTo("하고 싶은 일");
        assertThat(robot.get("sheetDone")).isEqualTo("다 만들었어");
    }

    @SuppressWarnings("unchecked")
    @Test void pickCardsKeepTwoLinesEach() throws Exception {
        var cards = (Map<String, Map<String, Object>>) blocks().get(1).get("cards");
        assertThat(cards).containsOnlyKeys("REPORTER", "AUTHOR", "ROBOT");
        assertThat(cards.get("ROBOT").get("title")).isEqualTo("나만의 집 짓기");
        cards.values().forEach(card -> assertThat((List<String>) card.get("lines")).hasSize(2));
    }

    @Test void credentialIsTheDreamHouseLicense() throws Exception {
        var credential = blocks().get(2);
        assertThat(credential.get("cardTitle")).isEqualTo("꿈의 집 건축가 자격증");
        assertThat(credential.toString()).contains("{owner}", "{workTitle}");
    }

    @Test void themeMovesOnlyTheRobotActivityToHousePrompts() throws Exception {
        var merged = ActivityContentService.merge(List.of(
                row("ROBOT", null, Map.of("labTag", "로봇 연구소")),
                row("ROBOT", "HG", blocks().get(0))));
        assertThat(ActivityContentService.robotTheme(merged)).isEqualTo(ActivityContentService.HOUSE);
        assertThat(ActivityContentService.promptActivity(merged, "ROBOT")).isEqualTo("HOUSE");
        assertThat(ActivityContentService.promptActivity(merged, "AUTHOR")).isEqualTo("AUTHOR");
        // 테마가 없는 이야기와 문구를 못 읽은 경우(빈 맵, 목)는 로봇 그대로다.
        var robotOnly = ActivityContentService.merge(List.of(row("ROBOT", null, Map.of("labTag", "로봇 연구소"))));
        assertThat(ActivityContentService.promptActivity(robotOnly, "ROBOT")).isEqualTo("ROBOT");
        assertThat(ActivityContentService.promptActivity(Map.of(), "ROBOT")).isEqualTo("ROBOT");
        assertThat(ActivityContentService.robotTheme((Map<String, Object>) null)).isEqualTo("ROBOT");
    }

    @Test void housePromptDrawsAFriendlyHouseFromTheChildsDescription() {
        String prompt = RealtimeImagePrompts.housePrompt("a round cloud house with candy windows");
        assertThat(prompt).contains("one complete house", "no witch", "CHILD'S HOUSE:", "candy windows");
        assertThat(prompt).doesNotContain("robot");
    }
}
