package com.qstory.backend.discord.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 디스코드 지표가 그라파나와 같은 내부·테스트 제외 기준(뷰)을 읽는지 지킨다. 쿼리 결과는 운영 DB에서 읽기 전용으로 비교했다(ADR 12-23). */
class DiscordMetricsRepositoryTest {

    @Test
    void funnelUsesSessionTrafficViewNotRecordedTrafficType() {
        assertThat(DiscordMetricsRepository.FUNNEL)
                .contains("join grafana.session_traffic st")
                .contains("st.traffic_type not in ('DEV', 'QA')")
                .doesNotContain("s.traffic_type");
    }

    @Test
    void signupsSkipTestLookingAccounts() {
        assertThat(DiscordMetricsRepository.SIGNUPS_BY_ROLE)
                .contains("not qa_test_account")
                .contains("not grafana.looks_like_test(");
    }

    @Test
    void launchRequestsAndSurveysUseGrafanaTestFlag() {
        assertThat(DiscordMetricsRepository.LAUNCH_NOTIFICATIONS)
                .contains("from grafana.launch_requests")
                .contains("not is_test");
        assertThat(DiscordMetricsRepository.SURVEYS)
                .contains("from grafana.survey_answers")
                .contains("not is_test");
    }
}
