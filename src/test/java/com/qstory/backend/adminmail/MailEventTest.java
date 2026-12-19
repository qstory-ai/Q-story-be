package com.qstory.backend.adminmail;

import static com.qstory.backend.adminmail.MailEventFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MailEventTest {

    @Test
    void winterSeedIsValidAndReadsLikeTheNotionCopy() {
        MailEvent w = winter();
        w.validate();
        assertThat(w.block().eyebrow()).isEqualTo("겨울방학 그림책 모험대 1기 · 5~7세");
        assertThat(w.block().schedule()).extracting(MailEvent.ScheduleItem::label).containsExactly("월", "수", "금");
        assertThat(w.block().icon()).isEqualTo("snow");
        assertThat(w.phases()).extracting(MailEvent.Phase::name).containsExactly("사전 신청 예고", "사전 신청");
        assertThat(w.phases().get(0).startsAt()).isEqualTo(WINTER_START);
        assertThat(w.phases().get(1).startsAt()).isEqualTo(PRESALE_OPENS);
        assertThat(w.phases().get(0).hasButton()).isFalse();
        assertThat(w.phases().get(1).hasButton()).isTrue();
        // 노션 원문 문장을 그대로 둔다(신청자 혜택 안내).
        assertThat(w.phases()).allSatisfy(p -> assertThat(p.notice())
                .contains("미리 신청하면 1월 4일부터 4주 이용권을 할인가로 구매할 수 있어요. 신청할 때는 결제하지 않아요."));
        // 시드 시작은 오늘(12-19) 이전이라 배포되면 바로 진행 중이다.
        assertThat(w.startsAt()).isBefore(kst("2026-12-19T00:00:00"));
    }

    @Test
    void winterPhaseFollowsTheClock() {
        MailEvent w = winter();
        assertThat(w.phaseAt(kst("2026-12-17T23:59:59"))).isEmpty();
        assertThat(w.phaseAt(kst("2026-12-19T10:00:00"))).contains(0);
        assertThat(w.phaseAt(kst("2026-12-27T23:59:59.999"))).contains(0);
        assertThat(w.phaseAt(PRESALE_OPENS)).contains(1);
        assertThat(w.phaseAt(kst("2027-01-03T23:59:59"))).contains(1);
        // 1월 4일 0시(서울)에 저절로 끝난다.
        assertThat(w.phaseAt(WINTER_END)).isEmpty();
        assertThat(MailEvent.active(List.of(w), WINTER_END)).isEmpty();
    }

    @Test
    void disabledEventIsNotActive() {
        MailEvent w = winter();
        MailEvent off = new MailEvent(w.id(), w.code(), w.name(), false, w.startsAt(), w.endsAt(), w.block(), w.phases(),
                w.createdAt(), w.updatedAt());
        assertThat(MailEvent.active(List.of(off), kst("2026-12-20T00:00:00"))).isEmpty();
    }

    @Test
    void latestStartingEventWinsWhenSeveralAreRunning() {
        Instant now = kst("2026-12-30T12:00:00");
        MailEvent winter = winter();
        MailEvent later = event("new-year", true, kst("2026-12-29T00:00:00"), kst("2027-01-10T00:00:00"),
                List.of(phase("새해", kst("2026-12-29T00:00:00"), null)));
        MailEvent laterButOff = event("off", false, kst("2026-12-30T00:00:00"), kst("2027-01-10T00:00:00"),
                List.of(phase("꺼짐", kst("2026-12-30T00:00:00"), null)));
        Optional<MailEvent.Slot> active = MailEvent.active(List.of(winter, later, laterButOff), now);
        assertThat(active).get().satisfies(s -> {
            assertThat(s.event().code()).isEqualTo("new-year");
            assertThat(s.phase().name()).isEqualTo("새해");
        });
    }

    @Test
    void phaseEndIsOwnEndThenNextStartThenEventEnd() {
        Instant s = kst("2027-02-01T00:00:00");
        MailEvent e = event("gap", true, s, kst("2027-02-10T00:00:00"), List.of(
                phase("1", s, kst("2027-02-03T00:00:00")),
                phase("2", kst("2027-02-05T00:00:00"), null)));
        assertThat(e.phaseAt(kst("2027-02-02T00:00:00"))).contains(0);
        // 1단계가 끝나고 2단계 전 빈 시간에는 진행 중이 아니다.
        assertThat(e.phaseAt(kst("2027-02-04T00:00:00"))).isEmpty();
        assertThat(MailEvent.active(List.of(e), kst("2027-02-04T00:00:00"))).isEmpty();
        assertThat(e.phaseAt(kst("2027-02-09T23:00:00"))).contains(1);
    }

    @Test
    void validateRejectsBrokenEvents() {
        Instant s = kst("2027-02-01T00:00:00");
        Instant end = kst("2027-02-10T00:00:00");
        assertThatThrownBy(() -> event("Bad Code", true, s, end, List.of(phase("1", s, null))).validate())
                .hasMessageContaining("이벤트 코드");
        assertThatThrownBy(() -> event("ok", true, end, s, List.of(phase("1", s, null))).validate())
                .hasMessageContaining("끝 시각");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of()).validate()).hasMessageContaining("단계를 하나 이상");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of(phase("1", kst("2027-02-05T00:00:00"), null),
                phase("2", kst("2027-02-03T00:00:00"), null))).validate()).hasMessageContaining("순서");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of(phase("1", kst("2027-03-01T00:00:00"), null))).validate())
                .hasMessageContaining("기간 안");
        var halfButton = new MailEvent.Phase("1", s, null, "", "보기", "");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of(halfButton)).validate()).hasMessageContaining("둘 다");
        var jsButton = new MailEvent.Phase("1", s, null, "", "보기", "javascript:alert(1)");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of(jsButton)).validate()).hasMessageContaining("버튼 링크");
    }

    @Test
    void storedJsonRoundTripsThroughRepositoryCodec() {
        MailEvent w = winter();
        var block = MailEventRepository.block(MailEventRepository.blockMap(w.block()));
        var phases = MailEventRepository.phases(w.phases().stream().map(MailEventRepository::phaseMap).toList());
        assertThat(block).isEqualTo(w.block());
        assertThat(phases).isEqualTo(w.phases());
        assertThat(MailEventRepository.time("2026-12-28T00:00:00+09:00")).isEqualTo(PRESALE_OPENS);
        assertThat(MailEventRepository.time("2026-12-27T15:00:00Z")).isEqualTo(PRESALE_OPENS);
    }
}
