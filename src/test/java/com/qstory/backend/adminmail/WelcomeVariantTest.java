package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class WelcomeVariantTest {

    private static final Instant OPENS = OffsetDateTime.parse(AdminMailService.DEFAULT_PRESALE_OPENS_AT).toInstant();
    private static final Instant JUST_BEFORE = OffsetDateTime.parse("2026-12-27T23:59:59.999+09:00").toInstant();
    private static final Instant LATER = OffsetDateTime.parse("2027-01-02T10:00:00+09:00").toInstant();

    @Test
    void defaultOpensAtMidnightSeoul() {
        assertThat(OPENS).isEqualTo(Instant.parse("2026-12-27T15:00:00Z"));
    }

    @Test
    void marketingBeforeOpenGetsOne() {
        assertThat(WelcomeVariant.pick(true, true, JUST_BEFORE, OPENS)).isEqualTo(WelcomeVariant.BEFORE_PRESALE);
    }

    @Test
    void marketingFromOpenInstantGetsTwo() {
        assertThat(WelcomeVariant.pick(true, true, OPENS, OPENS)).isEqualTo(WelcomeVariant.PRESALE_OPEN);
        assertThat(WelcomeVariant.pick(true, true, LATER, OPENS)).isEqualTo(WelcomeVariant.PRESALE_OPEN);
    }

    @Test
    void nonMarketingAlwaysGetsThree() {
        for (Instant now : new Instant[] {JUST_BEFORE, OPENS, LATER}) {
            assertThat(WelcomeVariant.pick(false, true, now, OPENS)).isEqualTo(WelcomeVariant.BASIC);
        }
    }

    @Test
    void winterOffGivesThreeEvenToMarketing() {
        assertThat(WelcomeVariant.pick(true, false, JUST_BEFORE, OPENS)).isEqualTo(WelcomeVariant.BASIC);
        assertThat(WelcomeVariant.pick(true, false, LATER, OPENS)).isEqualTo(WelcomeVariant.BASIC);
    }

    @Test
    void onlyBasicIsNotAdvertising() {
        assertThat(WelcomeVariant.BEFORE_PRESALE.advertising()).isTrue();
        assertThat(WelcomeVariant.PRESALE_OPEN.advertising()).isTrue();
        assertThat(WelcomeVariant.BASIC.advertising()).isFalse();
    }
}
