package com.qstory.backend.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ChildGivenNameTest {

    @Test
    void dropsTheOneSyllableSurnameOfAThreeSyllableHangulName() {
        assertThat(ChildGivenName.of("김민서")).isEqualTo("민서");
        assertThat(ChildGivenName.of(" 이하은 ")).isEqualTo("하은");
    }

    @Test
    void leavesOtherNamesAsTheyAre() {
        assertThat(ChildGivenName.of("민서")).isEqualTo("민서");
        assertThat(ChildGivenName.of("남궁민서")).isEqualTo("남궁민서");
        assertThat(ChildGivenName.of("김 민서")).isEqualTo("김 민서");
        assertThat(ChildGivenName.of("Minseo")).isEqualTo("Minseo");
        assertThat(ChildGivenName.of(" ")).isNull();
        assertThat(ChildGivenName.of(null)).isNull();
    }
}
