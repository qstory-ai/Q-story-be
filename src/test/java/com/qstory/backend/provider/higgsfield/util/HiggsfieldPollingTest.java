package com.qstory.backend.provider.higgsfield.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.qstory.backend.config.RealtimeImageProperties;
import org.junit.jupiter.api.Test;

/** 읽은 뒤 활동 그림을 빨리 보여 주는 설정. 활동 그림은 기본 1k·low, 상태 조회는 처음 8초 뒤부터 1.5초 간격. */
class HiggsfieldPollingTest {

    @Test
    void 활동_그림은_기본으로_1k_low이고_환경변수로_바꿀_수_있다() {
        RealtimeImageProperties defaults = new RealtimeImageProperties(
                true, "id", "secret", null, null, null, null, null, null, null, null, null);
        assertThat(defaults.activityResolution()).isEqualTo("1k");
        assertThat(defaults.activityQuality()).isEqualTo("low");
        assertThat(defaults.resolution()).isEqualTo("2k");

        RealtimeImageProperties custom = new RealtimeImageProperties(
                true, "id", "secret", null, null, null, null, null, null, null, " 2k ", "medium");
        assertThat(custom.activityResolution()).isEqualTo("2k");
        assertThat(custom.activityQuality()).isEqualTo("medium");
    }

    @Test
    void 상태는_처음_8초_뒤부터_1_5초마다_묻는다() {
        assertThat(HiggsfieldImageClient.pollWaitMs(0)).isEqualTo(8_000);
        assertThat(HiggsfieldImageClient.pollWaitMs(1)).isEqualTo(1_500);
        assertThat(HiggsfieldImageClient.pollWaitMs(30)).isEqualTo(1_500);
    }
}
