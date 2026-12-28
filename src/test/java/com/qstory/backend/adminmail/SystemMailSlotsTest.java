package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SystemMailSlotsTest {

    private static Map<String, String> with(SystemMail kind, String name, String value) {
        Map<String, String> m = new HashMap<>(SystemMailSlots.defaults(kind));
        m.put(name, value);
        return m;
    }

    @Test
    void onlyTheHtmlMailsHaveSlots() {
        assertThat(SystemMailSlots.has(SystemMail.EMAIL_VERIFICATION)).isTrue();
        assertThat(SystemMailSlots.has(SystemMail.WINTER_PREREG_CODE)).isTrue();
        assertThat(SystemMailSlots.has(SystemMail.WINTER_PREREG_CONFIRMED)).isTrue();
        assertThat(SystemMailSlots.has(SystemMail.WINTER_ORDER_PAID)).isTrue();
        assertThat(SystemMailSlots.has(SystemMail.PASSWORD_RESET)).isTrue();
        assertThat(SystemMailSlots.has(SystemMail.REPORTER_ARTICLE)).isFalse();
    }

    @Test
    void defaultsPassAndRequiredMarkMustStayInABodySlot() {
        for (SystemMail m : SystemMail.values()) {
            if (!SystemMailSlots.has(m)) continue;
            assertThat(SystemMailSlots.problem(m, m.defaultSubject(), SystemMailSlots.defaults(m))).as(m.key()).isNull();
        }
        SystemMail k = SystemMail.EMAIL_VERIFICATION;
        assertThat(SystemMailSlots.problem(k, k.defaultSubject(), with(k, "code", "번호"))).contains("{코드}").contains("본문 칸");
        // 다른 칸으로 옮기면 괜찮다.
        Map<String, String> moved = with(k, "code", "아래 번호");
        moved.put("guide", "번호는 {코드}예요");
        assertThat(SystemMailSlots.problem(k, k.defaultSubject(), moved)).isNull();
    }

    @Test
    void slotRules() {
        SystemMail k = SystemMail.WINTER_PREREG_CONFIRMED;
        assertThat(SystemMailSlots.problem(k, k.defaultSubject(), with(k, "thanks", " "))).contains("인사 제목").contains("비어");
        assertThat(SystemMailSlots.problem(k, k.defaultSubject(), with(k, "thanks", "두\n줄"))).contains("한 줄");
        assertThat(SystemMailSlots.problem(k, k.defaultSubject(), with(k, "intro", "두\n줄"))).isNull();
        assertThat(SystemMailSlots.problem(k, k.defaultSubject(), with(k, "thanks", "가".repeat(201)))).contains("200자");
        assertThat(SystemMailSlots.problem(k, k.defaultSubject(), with(k, "thanks", "{이름}님"))).contains("{이름}");
        assertThat(SystemMailSlots.problem(k, k.defaultSubject(), with(k, "thanks", "{이메일}님"))).isNull();
        assertThat(SystemMailSlots.problem(k, "두\n줄", SystemMailSlots.defaults(k))).contains("한 줄");
    }

    @Test
    void mergeKeepsKnownSlotsAndChangedKeepsOnlyEdits() {
        SystemMail k = SystemMail.EMAIL_VERIFICATION;
        Map<String, String> merged = SystemMailSlots.merge(k, Map.of("guide", "새\r\n안내", "unknown", "x"));
        assertThat(merged).containsEntry("guide", "새\n안내").doesNotContainKey("unknown").containsEntry("code", "{코드}");
        assertThat(SystemMailSlots.changed(k, merged)).containsOnlyKeys("guide");
    }

    @Test
    void textBodyFollowsSlotsAndKeepsKeyLines() {
        SystemMail.Text code = SystemMail.EMAIL_VERIFICATION.fill(SystemMail.EMAIL_VERIFICATION.defaults(),
                Map.of("코드", "482913", "분", "10"));
        assertThat(code.body()).startsWith("Q-Story 회원가입 인증번호예요\n\n").contains("인증 코드: 482913\n10분 안에 입력해 주세요");

        String basic = SystemMailSlots.text(SystemMail.WINTER_PREREG_CONFIRMED,
                with(SystemMail.WINTER_PREREG_CONFIRMED, "pass", "모험대 4주"), "BASIC");
        assertThat(basic).contains("이용권: 모험대 4주 기본형").contains("사전 신청자 구매가: 19,900원").doesNotContain("49,900")
                .contains("신청 이메일: {이메일}").contains("신청 내역 보기: {링크}\n").contains("1. 1월 이용권은 1월 11일까지")
                .doesNotContain("구매 안내 메일: {구매안내}");

        String guide = SystemMailSlots.text(SystemMail.WINTER_PURCHASE_GUIDE, SystemMailSlots.defaults(SystemMail.WINTER_PURCHASE_GUIDE),
                "PREMIUM");
        assertThat(guide).contains("{링크}").contains("{수신거부}").contains("49,900원");
    }
}
