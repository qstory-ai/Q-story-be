package com.qstory.backend.companionchat.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.companionchat.DialogueInput;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 동화작가 답마다 그림을 그릴지 고르는 규칙과, 고른 장면 id가 요청에서 읽히는지 고정한다. */
class AuthorTurnImageTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private static OpenRouterClient.CompanionReply reply(String mode, String kind, boolean end, boolean help) {
        return new OpenRouterClient.CompanionReply(mode, "우와!", "SLEEP-SPK-NARRATOR", null, null, null,
                kind, end, "빨래가 모인 섬", help, null, List.of(), null, null);
    }

    private DialogueInput author(String sceneId) throws Exception {
        return DialogueInput.fromBody(mapper.readTree("{\"activity\":\"AUTHOR\",\"workshop\":{\"topic\":\"드르렁 뒤 · 새로운 친구\","
                + "\"notes\":[],\"sceneId\":\"" + sceneId + "\"}}"));
    }

    @Test
    void drawsOnlyRealIdeasInTheAuthorActivity() throws Exception {
        var dialogue = author("SLEEP-F12");
        assertThat(CompanionChatPipelineService.authorTurnWanted(dialogue, reply("NORMAL", "ANSWER", false, false))).isTrue();
        assertThat(CompanionChatPipelineService.authorTurnWanted(dialogue, reply("GENTLE_REDIRECT", "ANSWER", false, false))).isFalse();
        assertThat(CompanionChatPipelineService.authorTurnWanted(dialogue, reply("NORMAL", "CLOSE", false, false))).isFalse();
        assertThat(CompanionChatPipelineService.authorTurnWanted(dialogue, reply("NORMAL", "ANSWER", true, false))).isFalse();
        assertThat(CompanionChatPipelineService.authorTurnWanted(dialogue, reply("NORMAL", "ANSWER", false, true))).isFalse();
        var reporter = DialogueInput.fromBody(mapper.readTree("{\"activity\":\"REPORTER\",\"workshop\":{\"topic\":\"인터뷰\",\"notes\":[]}}"));
        assertThat(CompanionChatPipelineService.authorTurnWanted(reporter, reply("NORMAL", "ANSWER", false, false))).isFalse();
    }

    @Test
    void readsTheSelectedSceneAndKeepsItWithStoryFacts() throws Exception {
        var dialogue = author("SLEEP-F12");
        assertThat(dialogue.workshop().sceneId()).isEqualTo("SLEEP-F12");
        var withFacts = dialogue.withWorkshopFacts("대본", "https://cdn/f12.webp");
        assertThat(withFacts.workshop().sceneId()).isEqualTo("SLEEP-F12");
        assertThat(withFacts.workshop().sceneImageUrl()).isEqualTo("https://cdn/f12.webp");
        assertThat(author("../etc").workshop().sceneId()).isNull();
    }
}
