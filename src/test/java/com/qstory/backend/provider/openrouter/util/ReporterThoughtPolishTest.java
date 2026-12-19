package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 기자의 생각 한마디 다듬기(12-15). "기자님은 ~라고 했어요." 꼴이 아니면 아이가 한 말을 따옴표로 옮긴다. */
class ReporterThoughtPolishTest {

    @Test
    void usesReportedSpeech() {
        assertThat(OpenRouterClient.polishedThought("그레텔은 참. 용감하고. 음 멋있는 아이인 거 같애",
                "\"기자님은 그레텔이 참 용감하고 멋있는 아이 같다고 했어요.\""))
                .isEqualTo("기자님은 그레텔이 참 용감하고 멋있는 아이 같다고 했어요.");
        assertThat(OpenRouterClient.polishedThought("두두도 잠이 필요해", "기자님은 두두도 잠이 필요하다고 했어요"))
                .isEqualTo("기자님은 두두도 잠이 필요하다고 했어요.");
    }

    @Test
    void quotesTheChildWhenPolishedIsOffShape() {
        String raw = "두두도 잠이 필요해.";
        String fallback = "기자님은 \"두두도 잠이 필요해\"라고 했어요.";
        assertThat(OpenRouterClient.polishedThought(raw, "  ")).isEqualTo(fallback);
        assertThat(OpenRouterClient.polishedThought(raw, "두두도 잠이 필요해.")).isEqualTo(fallback);
        assertThat(OpenRouterClient.polishedThought(raw,
                "기자님은 두두도 잠이 꼭 필요하고 잠을 자야 키도 크고 튼튼해진다고 생각한다고 했어요.")).isEqualTo(fallback);
    }

    @Test
    void emptyWhenNoThought() {
        assertThat(OpenRouterClient.polishedThought(null, "기자님은 지어낸 생각을 했어요.")).isEmpty();
        assertThat(OpenRouterClient.polishedThought(" ", "기자님은 지어낸 생각을 했어요.")).isEmpty();
    }

    /** 파일럿 12-16: 아이가 옆 선생님에게 한 말이 생각 칸에 실렸다. 모델이 생각이 아니라고 하면 칸을 비운다. */
    @Test
    void emptyWhenTheWordsWereNotAThought() {
        assertThat(OpenRouterClient.polishedThought("아까. 로봇이 되는 방법 알려주라고 말했어. 아니, 그거 말고.", "", false)).isEmpty();
        assertThat(OpenRouterClient.polishedThought("두두도 잠이 필요해", "기자님은 두두도 잠이 필요하다고 했어요.", false)).isEmpty();
        assertThat(OpenRouterClient.polishedThought("두두도 잠이 필요해", "기자님은 두두도 잠이 필요하다고 했어요.", true))
                .isEqualTo("기자님은 두두도 잠이 필요하다고 했어요.");
    }
}
