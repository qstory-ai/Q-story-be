package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class SystemMailHtmlTest {

    private static final Map<String, String> CODE = Map.of("코드", "123456", "분", "10");

    private static SystemMailHtml.Rendered code(SystemMail kind, Map<String, String> slots, Map<String, String> values) {
        return SystemMailHtml.render(kind, slots, values, null, false);
    }

    private static SystemMailHtml.Rendered confirmed(Map<String, String> slots, String email, String product, boolean optIn, String link) {
        return SystemMailHtml.render(SystemMail.WINTER_PREREG_CONFIRMED, slots,
                Map.of("이메일", email, "구매안내", optIn ? "받기로 하셨어요" : "받지 않기로 하셨어요", "링크", link), product, optIn);
    }

    @Test
    void codeMailShowsTheCodeAndMinutes() {
        SystemMailHtml.Rendered r = code(SystemMail.EMAIL_VERIFICATION, Map.of(), CODE);
        assertThat(r.html()).contains(">123456<").contains("10분 안에 입력해 주세요").contains("Q-Story 회원가입<br>인증번호예요")
                .contains("cid:system-logo").contains("인증번호 123456 · 10분 안에 입력해 주세요.")
                .contains("<a href=\"mailto:qstoryai@gmail.com\"");
        assertThat(r.inline()).containsOnlyKeys("system-logo");
        assertThat(r.inline().get("system-logo").bytes()).isNotEmpty();
        assertThat(code(SystemMail.WINTER_PREREG_CODE, Map.of(), CODE).html())
                .contains("그림책 모험대 사전 신청<br>인증번호예요").doesNotContain("Q-Story 회원가입");
    }

    @Test
    void editedSlotsAreUsedWithMarksFilledAndEscaped() {
        String html = code(SystemMail.EMAIL_VERIFICATION,
                Map.of("guide", "<b>번호</b>를 넣어요 & {분}분", "code", "코드 {코드}", "notice", "첫 줄\n둘째 줄"), CODE).html();
        assertThat(html).contains("&lt;b&gt;번호&lt;/b&gt;를 넣어요 &amp; 10분").doesNotContain("<b>번호")
                .contains(">코드 123456<").contains("첫 줄<br>둘째 줄");
    }

    @Test
    void valuesAreEscaped() {
        assertThat(code(SystemMail.WINTER_PREREG_CODE, Map.of(), Map.of("코드", "<b>1&2</b>", "분", "5")).html())
                .contains("&lt;b&gt;1&amp;2&lt;/b&gt;").doesNotContain("<b>1");

        SystemMailHtml.Rendered done = confirmed(Map.of(), "x\"><script>@a.co", "BASIC", true, "https://q.test/winter?view=me&a=\"1\"");
        assertThat(done.html()).contains("x&quot;&gt;&lt;script&gt;@a.co").doesNotContain("<script>")
                .contains("href=\"https://q.test/winter?view=me&amp;a=&quot;1&quot;\"");
    }

    @Test
    void confirmedShowsOnlyTheChosenProductPrice() {
        String basic = confirmed(Map.of(), "p@a.co", "BASIC", true, "https://q.test/winter?view=me").html();
        assertThat(basic).contains("기본형 19,900원").contains("정가 24,900원").doesNotContain("49,900").contains(">받기<");

        String undecided = confirmed(Map.of(), "p@a.co", "UNDECIDED", false, "https://q.test/winter?view=me").html();
        assertThat(undecided).contains("기본형 19,900원").contains("프리미엄 49,900원").contains(">받지 않기<")
                .contains("오늘 결제한 금액").contains(">0원<").doesNotContain("16,900").doesNotContain("실물책");
    }

    @Test
    void confirmedUsesEverySlot() {
        Map<String, String> slots = new java.util.LinkedHashMap<>();
        for (SystemMailSlots.Slot s : SystemMailSlots.of(SystemMail.WINTER_PREREG_CONFIRMED)) {
            slots.put(s.name(), "칸-" + s.name());
        }
        String html = confirmed(slots, "p@a.co", null, true, "https://q.test/w").html();
        for (String name : slots.keySet()) assertThat(html).as(name).contains("칸-" + name);
    }

    @Test
    void previewInlinesImagesAsDataUrls() {
        String preview = SystemMailHtml.preview(confirmed(Map.of(), "p@a.co", null, true, "https://q.test/w"));
        assertThat(preview).doesNotContain("cid:").contains("src=\"data:image/jpeg;base64,").contains("src=\"data:image/png;base64,");
    }

    @Test
    void passwordResetReusesTheCodeLayoutWithAButton() {
        SystemMail k = SystemMail.PASSWORD_RESET;
        String link = "https://q.test/reset-password?token=a+b&x=\"1\"";
        SystemMailHtml.Rendered r = SystemMailHtml.render(k, Map.of(), Map.of("링크", link, "분", "30"), null, false);
        String escaped = "https://q.test/reset-password?token=a+b&amp;x=&quot;1&quot;";
        assertThat(r.html()).contains("cid:system-logo").contains("Q-Story 비밀번호<br>재설정 안내예요")
                .contains("<a href=\"" + escaped + "\"").contains(">새 비밀번호 정하기</a>")
                .contains("링크는 30분 동안 한 번만 쓸 수 있어요").contains("붙여 넣어 주세요.<br>" + escaped)
                .contains("background:" + SystemMailHtml.CODE_BG).doesNotContain("x=\"1\"")
                .doesNotContainPattern("\\{[^{}\\s]{1,10}}");
        assertThat(r.inline()).containsOnlyKeys("system-logo");

        // 버튼 글자만 고쳐도 주소는 그대로 버튼에 남는다.
        assertThat(SystemMailHtml.render(k, Map.of("button", "바꾸러 가기"), Map.of("링크", "https://q.test/r", "분", "30"), null, false).html())
                .contains("<a href=\"https://q.test/r\"").contains(">바꾸러 가기</a>");
    }

    @Test
    void orderPaidShowsTheOrderAndHidesAnEmptyDiscount() {
        SystemMail k = SystemMail.WINTER_ORDER_PAID;
        SystemMailHtml.Rendered r = SystemMailHtml.render(k, SystemMailSlots.defaults(k), k.samples(), null, false);
        assertThat(r.html()).contains("cid:system-order-paid-header").contains("W0123").contains("parent@example.com")
                .contains("2027. 1. 4 ~ 2. 3").contains("사전 신청 할인").contains("−5,000원").contains("19,900원")
                .contains("그림책 모험대 1기 · 4주 · 기본형").contains("1월 4일 · 그림책 세계로 출발!").contains("1월 9일 오전 9시")
                .contains("href=\"https://demo.qstory.ai.kr/winter/order\"").contains("<a href=\"mailto:qstoryai@gmail.com\"")
                .doesNotContain("16,900").doesNotContainPattern("\\{[^{}\\s]{1,10}}");
        assertThat(r.inline()).containsOnlyKeys("system-order-paid-header", "system-wave-sky", "system-order-paid-cover",
                "system-prereg-village", "system-footer-logo");
        r.inline().values().forEach(img -> assertThat(img.bytes()).isNotEmpty());

        Map<String, String> noDiscount = new java.util.HashMap<>(k.samples());
        noDiscount.put("할인", "");
        assertThat(SystemMailHtml.render(k, SystemMailSlots.defaults(k), noDiscount, null, false).html()).doesNotContain("사전 신청 할인");
        assertThat(SystemMailTemplates.html(k, k.defaultSubject(), SystemMailSlots.defaults(k), noDiscount, null, false).text().body())
                .doesNotContain("사전 신청 할인").contains("결제 금액: 19,900원");
    }
}
