package com.qstory.backend.provider.openrouter.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** QA 12-18: 기사 본문의 "단이 기자님", 로봇·집 이름 끝의 "활동지". */
class ReporterNameAndWorkTitleTest {

    private static final String FACTS = "단이는 잠자기 싫어한다. 꼬마 로봇 두두가 단이 대신 자 준다.";

    @Test
    void dropsBookCharacterNameBeforeReporter() {
        String body = "단이 기자님은 꼬마 로봇 두두를 만나 물어봤습니다. 단이 기자님은 단이를 위해 깃발을 만든 두두가 용감하다고 했어요.";
        assertThat(OpenRouterClient.unnamedReporter(body, FACTS, "두두"))
                .isEqualTo("기자님은 꼬마 로봇 두두를 만나 물어봤습니다. 기자님은 단이를 위해 깃발을 만든 두두가 용감하다고 했어요.");
        assertThat(OpenRouterClient.unnamedReporter("두두 기자가 물었어요.", FACTS, "두두")).isEqualTo("기자가 물었어요.");
    }

    @Test
    void keepsNonNameWords() {
        String body = "꼬마 기자님은 두두에게 물었어요. 멋진 기자님이에요. 기자님은 웃었어요.";
        assertThat(OpenRouterClient.unnamedReporter(body, FACTS, "두두")).isEqualTo(body);
        assertThat(OpenRouterClient.unnamedReporter("", FACTS, "두두")).isEmpty();
        assertThat(OpenRouterClient.unnamedReporter(null, FACTS, "두두")).isEmpty();
    }

    @Test
    void stripsWorksheetSuffixFromTitle() {
        assertThat(OpenRouterClient.workTitle("하늘을 나는 빨간색 금색 로봇 활동지")).isEqualTo("하늘을 나는 빨간색 금색 로봇");
        assertThat(OpenRouterClient.workTitle("구름 위 과자 집 설계 활동지")).isEqualTo("구름 위 과자 집");
        assertThat(OpenRouterClient.workTitle("바다 속 유리 집 설계도")).isEqualTo("바다 속 유리 집");
        assertThat(OpenRouterClient.workTitle("하늘을 나는 빨간 로봇")).isEqualTo("하늘을 나는 빨간 로봇");
        assertThat(OpenRouterClient.workTitle("활동지")).isEqualTo("활동지");
    }
}
