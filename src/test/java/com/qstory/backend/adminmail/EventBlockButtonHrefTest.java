package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 사전 신청 유입 경로 - 메일 단계 버튼 주소에는 from=email이 붙어 앱·랜딩이 메일에서 온 사람을 따로 센다. */
class EventBlockButtonHrefTest {

    @Test
    void addsEmailOriginToWebLinks() {
        assertThat(EventBlockRenderer.buttonHref("https://demo.qstory.ai.kr/login?next=/"))
                .isEqualTo("https://demo.qstory.ai.kr/login?next=/&from=email");
        assertThat(EventBlockRenderer.buttonHref("https://qstory.ai.kr/winter"))
                .isEqualTo("https://qstory.ai.kr/winter?from=email");
        assertThat(EventBlockRenderer.buttonHref("https://qstory.ai.kr/winter?utm_source=email&utm_campaign=winter_beta#apply"))
                .isEqualTo("https://qstory.ai.kr/winter?utm_source=email&utm_campaign=winter_beta&from=email#apply");
        assertThat(EventBlockRenderer.buttonHref(" https://qstory.ai.kr/? "))
                .isEqualTo("https://qstory.ai.kr/?from=email");
    }

    @Test
    void keepsAnExistingOriginAndNonWebLinks() {
        assertThat(EventBlockRenderer.buttonHref("https://qstory.ai.kr/winter?from=landing"))
                .isEqualTo("https://qstory.ai.kr/winter?from=landing");
        assertThat(EventBlockRenderer.buttonHref("mailto:hello@qstory.ai.kr")).isEqualTo("mailto:hello@qstory.ai.kr");
        assertThat(EventBlockRenderer.buttonHref(null)).isEmpty();
    }
}
