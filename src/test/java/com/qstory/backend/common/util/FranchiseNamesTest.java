package com.qstory.backend.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FranchiseNamesTest {

    @Test
    void scrubsTheRobotNameSeenInQa1215() {
        assertThat(FranchiseNames.scrubKorean("단이를 위해 언제나 출동하는 아이언맨 로봇"))
                .isEqualTo("단이를 위해 언제나 출동하는 영웅 로봇");
        assertThat(FranchiseNames.scrubKorean("아이언 맨처럼 하늘을 나는 Iron Man 로봇"))
                .isEqualTo("영웅처럼 하늘을 나는 영웅 로봇");
    }

    @Test
    void fixesTheParticleAfterANameWithoutFinalConsonant() {
        assertThat(FranchiseNames.scrubKorean("범블비가 좋아서 노란색이야")).isEqualTo("영웅이 좋아서 노란색이야");
        assertThat(FranchiseNames.scrubKorean("베이맥스는 따뜻해")).isEqualTo("영웅은 따뜻해");
        assertThat(FranchiseNames.scrubKorean("옵티머스 프라임를 닮은 로봇")).isEqualTo("영웅을 닮은 로봇");
        assertThat(FranchiseNames.scrubKorean("아이언맨이야")).isEqualTo("영웅이야");
        assertThat(FranchiseNames.scrubKorean("아이언맨로봇")).isEqualTo("영웅로봇");
    }

    @Test
    void leavesOrdinaryTextAlone() {
        assertThat(FranchiseNames.scrubKorean("하늘을 나는 빨간 로봇")).isEqualTo("하늘을 나는 빨간 로봇");
        assertThat(FranchiseNames.scrubKorean(null)).isNull();
        assertThat(FranchiseNames.containsAny("단이를 지키는 아이언맨 로봇")).isTrue();
        assertThat(FranchiseNames.containsAny("단이를 지키는 별빛 로봇")).isFalse();
    }
}
