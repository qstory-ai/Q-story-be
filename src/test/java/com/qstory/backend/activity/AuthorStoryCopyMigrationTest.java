package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 120 마이그레이션의 동화 작가 문구가 화면이 읽는 모양인지 확인한다.
 * 단위 테스트는 Flyway를 돌리지 않으므로 SQL의 JSON 덩어리를 직접 읽어 합쳐 본다.
 */
class AuthorStoryCopyMigrationTest {
    private static final Path SQL = Path.of("src/main/resources/db/schema/120-author-story-copy.sql");
    private static final Set<String> ICONS = Set.of("cookie", "dino", "star", "island", "flag", "heart");
    private final ObjectMapper mapper = new ObjectMapper();

    private List<Map<String, Object>> blocks() throws Exception {
        var matcher = Pattern.compile("[$]json[$](.*?)[$]json[$]", Pattern.DOTALL).matcher(Files.readString(SQL));
        List<Map<String, Object>> found = new ArrayList<>();
        while (matcher.find()) found.add(mapper.readValue(matcher.group(1), new TypeReference<Map<String, Object>>() {}));
        return found;
    }

    private static ActivityContent row(String storyId, Map<String, Object> content) {
        var row = new ActivityContent();
        row.setActivity("AUTHOR"); row.setStoryId(storyId); row.setContent(content);
        return row;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> cards(Map<String, Object> author) {
        return (List<Map<String, Object>>) author.get("themeCards");
    }

    @Test void everyBlockHasValidThemeCards() throws Exception {
        var found = blocks();
        assertThat(found).hasSize(3);
        for (var content : found) {
            assertThat(cards(content)).hasSizeBetween(1, 6).allSatisfy(card -> {
                assertThat(card.get("title")).asString().isNotBlank();
                assertThat(card.get("note")).asString().isNotBlank();
                assertThat(ICONS).contains((String) card.get("icon"));
            });
        }
        assertThat(cards(found.get(0))).hasSize(3);
    }

    @SuppressWarnings("unchecked")
    @Test void sleepRowReplacesCardsAndKeepsDefaultKeys() throws Exception {
        var found = blocks();
        var defaults = new java.util.HashMap<>(found.get(0));
        defaults.put("chooseLabel", "어디서 이야기를 이어 볼까?");
        var merged = ActivityContentService.merge(List.of(row("SLEEP", found.get(1)), row(null, defaults)));
        var author = (Map<String, Object>) merged.get("AUTHOR");
        assertThat(cards(author)).extracting(card -> card.get("title")).containsExactly("과자 섬", "공룡 섬", "별빛 섬");
        assertThat(author.get("themeCta")).isEqualTo("섬 고르러 가기");
        assertThat(author.get("chooseLabel")).isEqualTo("어디서 이야기를 이어 볼까?");
        assertThat(author.get("notesTitle")).isEqualTo("{owner}의 이야기 노트");
    }
}
