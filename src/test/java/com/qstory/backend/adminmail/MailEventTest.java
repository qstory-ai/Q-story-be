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
    void winterSeedIsValidAndReadsLikeTheFigmaCopy() {
        MailEvent w = winter();
        w.validate();
        assertThat(w.block().eyebrow()).isEqualTo("겨울방학 그림책 모험대 1기 · 4~9세");
        // 196 이후 목록 이름은 요일 대신 1/2/3이다(MAIL-02 04).
        assertThat(w.block().schedule()).extracting(MailEvent.ScheduleItem::label).containsExactly("1", "2", "3");
        assertThat(w.block().intro()).contains("**시작한 날부터 4주 동안 매주 새 그림책 한 편과**");
        assertThat(w.block().icon()).isEqualTo("snow");
        assertThat(w.phases()).extracting(MailEvent.Phase::name).containsExactly("사전 신청 예고", "사전 신청");
        assertThat(w.phases().get(0).startsAt()).isEqualTo(WINTER_START);
        assertThat(w.phases().get(1).startsAt()).isEqualTo(PRESALE_OPENS);
        assertThat(w.phases().get(0).hasButton()).isFalse();
        assertThat(w.phases().get(1).hasButton()).isTrue();
        // 피그마 MAIL-01 04 티켓 문구(177). 첫 문단이 티켓 제목, 둘째 문단이 점선 아래 안내다.
        assertThat(w.phases().get(0).notice()).startsWith("**12월 28일**, 회원 홈에서\n사전 신청을 시작해요.\n\n");
        assertThat(w.phases().get(0).notice()).endsWith("사전 신청 시, 1월 4일부터 4주 이용권을\n할인가로 구매할 수 있어요.");
        // 사전 신청 단계는 196의 티켓 문구, 강조 한 줄, 가격표, 기간을 쓴다.
        MailEvent.Phase presale = w.phases().get(1);
        assertThat(presale.notice()).startsWith("지금 사전 신청하면\n**최대 10,000원 할인**돼요.");
        assertThat(presale.buttonLabel()).isEqualTo("사전 신청하러 가기 →");
        assertThat(presale.badge()).isEqualTo("1월 3일까지 사전 신청하면 최대 10,000원 할인!");
        assertThat(presale.prices()).containsExactly(
                new MailEvent.Price("기본형", "5,000원 할인", "24,900원", "19,900원"),
                new MailEvent.Price("프리미엄", "10,000원 할인", "59,900원", "49,900원"));
        assertThat(presale.periods()).containsExactly(
                new MailEvent.Period("사전 신청 기간", "12월 28일~1월 3일"),
                new MailEvent.Period("1월 이용권 구매 기간", "1월 11일까지"));
        assertThat(w.phases().get(0).badge()).isEmpty();
        assertThat(w.phases().get(0).prices()).isEmpty();
        assertThat(w.block().schedule().get(1).text()).isEqualTo("책 속 주인공과 대화를 나누며\n궁금했던 걸 직접 물어봐요.");
        // 시드 시작은 오늘(12-19) 이전이라 배포되면 바로 진행 중이다.
        assertThat(w.startsAt()).isBefore(kst("2026-12-19T00:00:00"));
    }

    /** 177은 174 원문 그대로인 행만 바꾼다. 조건 글자가 174 시드와 한 글자라도 다르면 운영 DB에서 아무것도 안 바뀐다. */
    @Test
    void figmaCopyMigrationMatchesTheSeedExactly() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<String> seed = jsonLiterals(java.nio.file.Files.readString(SEED), "insert into public.mail_event");
        List<String> copy = jsonLiterals(java.nio.file.Files.readString(FIGMA_COPY), "update public.mail_event");
        assertThat(copy).hasSize(4);
        assertThat(mapper.readTree(copy.get(1))).isEqualTo(mapper.readTree(seed.get(0)));
        assertThat(mapper.readTree(copy.get(3))).isEqualTo(mapper.readTree(seed.get(1)));
        // 바뀌는 칸은 문구뿐이다. 그림(snow), 단계 이름, 시각, 버튼은 그대로다.
        var oldBlock = mapper.readTree(seed.get(0));
        var newBlock = mapper.readTree(copy.get(0));
        assertThat(newBlock.get("icon")).isEqualTo(oldBlock.get("icon"));
        assertThat(newBlock.get("eyebrow")).isEqualTo(oldBlock.get("eyebrow"));
        assertThat(newBlock.get("title")).isEqualTo(oldBlock.get("title"));
        var oldPhases = mapper.readTree(seed.get(1));
        var newPhases = mapper.readTree(copy.get(2));
        for (int i = 0; i < oldPhases.size(); i++) {
            for (String key : List.of("name", "startsAt", "endsAt", "buttonLabel", "buttonUrl")) {
                assertThat(newPhases.get(i).get(key)).isEqualTo(oldPhases.get(i).get(key));
            }
        }
    }

    /** 186은 177까지 돌린 머리 라벨과 글자가 같아야 운영 DB에서 바뀐다. 바뀌는 건 나이뿐이다. */
    @Test
    void ageMigrationMatchesTheFigmaCopyEyebrow() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<String> copy = jsonLiterals(java.nio.file.Files.readString(FIGMA_COPY), "update public.mail_event");
        String before = mapper.readTree(copy.get(0)).get("eyebrow").asText();
        List<String> age = ageMigration();
        assertThat(age).hasSize(2);
        assertThat(age.get(1)).isEqualTo(before);
        assertThat(age.get(0)).isEqualTo(before.replace("5~7세", "4~9세"));
    }

    /** 188은 177까지 돌린 사전 신청 단계 이름, 주소와 글자가 같아야 운영 DB에서 바뀐다. 바뀌는 건 버튼 주소뿐이다. */
    @Test
    void winterPageMigrationMatchesThePresalePhase() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<String> copy = jsonLiterals(java.nio.file.Files.readString(FIGMA_COPY), "update public.mail_event");
        var presale = mapper.readTree(copy.get(2)).get(1);
        List<String> page = winterPageMigration();
        assertThat(page).containsExactly("https://demo.qstory.ai.kr/winter",
                presale.get("name").asText(), presale.get("buttonUrl").asText());
        MailEvent.Phase after = winter().phases().get(1);
        assertThat(after.buttonUrl()).isEqualTo("https://demo.qstory.ai.kr/winter");
        assertThat(winter().phases().get(0).buttonUrl()).isEmpty();
    }

    /** 196은 177·186·188을 거친 값과 글자가 같아야 운영 DB에서 바뀐다. 조건 글자가 하나라도 다르면 아무것도 안 바뀐다. */
    @Test
    void preregTicketMigrationMatchesThePreviousValues() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<String> copy = jsonLiterals(java.nio.file.Files.readString(FIGMA_COPY), "update public.mail_event");
        var block = mapper.readTree(copy.get(0));
        var presale = mapper.readTree(copy.get(2)).get(1);
        var t = preregTicketMigration();
        assertThat(t.get("introWas")).isEqualTo(block.get("intro").asText());
        assertThat(t.get("labelsWas")).isEqualTo(List.of(
                block.get("schedule").get(0).get("label").asText(),
                block.get("schedule").get(1).get("label").asText(),
                block.get("schedule").get(2).get("label").asText()));
        assertThat(t.get("noticeWas")).isEqualTo(presale.get("notice").asText());
        assertThat(t.get("buttonLabelWas")).isEqualTo(presale.get("buttonLabel").asText());
        // 196이 실제로 적용돼 새 값이 들어갔다.
        MailEvent w = winter();
        assertThat(w.block().intro()).isEqualTo(t.get("intro"));
        assertThat(w.phases().get(1).notice()).isEqualTo(t.get("notice"));
        assertThat(w.phases().get(1).buttonLabel()).isEqualTo(t.get("buttonLabel"));
        // 바뀌는 칸 말고는 그대로다.
        assertThat(w.phases().get(1).name()).isEqualTo(presale.get("name").asText());
        assertThat(w.phases().get(0).notice()).isEqualTo(mapper.readTree(copy.get(2)).get(0).get("notice").asText());
    }

    @Test
    void phaseRowsAreValidated() {
        MailEvent w = winter();
        MailEvent.Phase p = w.phases().get(1);
        java.util.function.Function<MailEvent.Phase, MailEvent> with = q -> new MailEvent(w.id(), w.code(), w.name(), true,
                w.startsAt(), w.endsAt(), w.block(), List.of(w.phases().get(0), q), w.createdAt(), w.updatedAt());
        MailEvent.Price ok = new MailEvent.Price("기본형", "", "", "19,900원");
        assertThatThrownBy(() -> with.apply(new MailEvent.Phase(p.name(), p.startsAt(), p.endsAt(), p.notice(), p.buttonLabel(),
                p.buttonUrl(), p.badge(), List.of(ok, ok, ok, ok, ok), p.periods())).validate())
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> with.apply(new MailEvent.Phase(p.name(), p.startsAt(), p.endsAt(), p.notice(), p.buttonLabel(),
                p.buttonUrl(), p.badge(), List.of(new MailEvent.Price("기본형", "", "", "")), p.periods())).validate())
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> with.apply(new MailEvent.Phase(p.name(), p.startsAt(), p.endsAt(), p.notice(), p.buttonLabel(),
                p.buttonUrl(), p.badge(), p.prices(), List.of(new MailEvent.Period("기간", "")))).validate())
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> with.apply(new MailEvent.Phase(p.name(), p.startsAt(), p.endsAt(), p.notice(), p.buttonLabel(),
                p.buttonUrl(), "줄\n바꿈", p.prices(), p.periods())).validate())
                .isInstanceOf(RuntimeException.class);
        // 가격 없는 단계(예고)는 그대로 통과한다.
        with.apply(new MailEvent.Phase(p.name(), p.startsAt(), p.endsAt(), p.notice(), p.buttonLabel(), p.buttonUrl())).validate();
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
