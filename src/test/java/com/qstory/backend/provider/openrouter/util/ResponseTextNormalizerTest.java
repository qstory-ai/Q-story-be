package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ResponseTextNormalizerTest {

    private final ResponseTextNormalizer normalizer = new ResponseTextNormalizer();

    @Test
    void fixesKnownMisspellingsAndLeavesTheRestAlone() {
        assertThat(normalizer.normalizeKoreanResponseText("새가 날개를 날개짓하며 살쳐보다 다가지지 않았어."))
                .isEqualTo("새가 날갯짓하며 살펴보다 다가가지 않았어.");
        assertThat(normalizer.normalizeKoreanResponseText("그대로야.")).isEqualTo("그대로야.");
        // QA 12-15: 모델이 "맡"을 "믯"으로 냈다.
        assertThat(normalizer.normalizeKoreanResponseText("열쇠를 믯고 오게 하려는 거야?"))
                .isEqualTo("열쇠를 맡고 오게 하려는 거야?");
    }

    @Test
    void dropsForeignWordsMixedIntoKoreanButKeepsShortWordsAndOurName() {
        assertThat(normalizer.normalizeKoreanResponseText("구름 깃발이라니, 정말 davvero 멋진 생각이야!"))
                .isEqualTo("구름 깃발이라니, 정말 멋진 생각이야!");
        assertThat(normalizer.normalizeKoreanResponseText("와, 진짜 wonderful!")).isEqualTo("와, 진짜!");
        assertThat(normalizer.normalizeKoreanResponseText("TV 보면서 OK 했구나. Q-Story 친구야."))
                .isEqualTo("TV 보면서 OK 했구나. Q-Story 친구야.");
        assertThat(normalizer.normalizeKoreanResponseText("Hello there")).isEqualTo("Hello there");
    }

    @Test
    void dropsVietnameseAndOtherAccentedWordsEvenWhenShort() {
        // QA 12-12 로봇 활동: "thật"의 ậ가 예전 범위(À-ÿ) 밖이라 걸러지지 않았다.
        assertThat(normalizer.normalizeKoreanResponseText("풍선이 달린 집이라니 thật 정말 멋지다!"))
                .isEqualTo("풍선이 달린 집이라니 정말 멋지다!");
        assertThat(normalizer.normalizeKoreanResponseText("정말 rất 좋아, très 멋져."))
                .isEqualTo("정말 좋아, 멋져.");
        // 성조 부호가 따로 붙은 꼴(NFD)도 한 단어로 본다.
        assertThat(normalizer.normalizeKoreanResponseText("와 thật 멋지다")).isEqualTo("와 멋지다");
        assertThat(normalizer.normalizeKoreanResponseText("TV랑 AI 로봇이야. Q-Story 친구.")).isEqualTo("TV랑 AI 로봇이야. Q-Story 친구.");
    }
}
