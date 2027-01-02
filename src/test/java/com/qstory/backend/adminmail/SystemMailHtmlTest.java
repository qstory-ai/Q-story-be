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
        assertThat(basic).contains("그림책 모험대 1기 · 기본형").doesNotContain("4주 기본형").contains("디지털 이용권 · 실물책 미포함")
                .contains("24,900원").contains("19,900원").doesNotContain("49,900").doesNotContain("오늘 결제한 금액")
                .doesNotContain("color:#fa5252").doesNotContain("border-top:2px dashed");
        String premium = confirmed(Map.of(), "p@a.co", "PREMIUM", true, "https://q.test/winter?view=me").html();
        assertThat(premium).contains("프리미엄").contains("맞춤 PDF · 실물책 1권").contains("59,900원").contains("49,900원")
                .doesNotContain("19,900");

        String undecided = confirmed(Map.of(), "p@a.co", "UNDECIDED", false, "https://q.test/winter?view=me").html();
        assertThat(undecided).contains("기본형 19,900원").contains("프리미엄 49,900원").doesNotContain(">0원<")
                .doesNotContain("16,900").doesNotContain("이용권 구성");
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
                .contains("2027. 1. 4 – 2. 3").contains("사전 신청 할인").contains("−5,000원").contains("19,900원")
                .contains("그림책 모험대 1기 · 기본형").contains("그림책 세계로 출발!").contains("이번 주 모험 돌아보기")
                .contains(">4</div>").contains("<a href=\"mailto:qstoryai@gmail.com\"").contains("background:#f1f3f4")
                .doesNotContain("실물 모험책").doesNotContain("구매 내역 보기")
                .doesNotContain("16,900").doesNotContainPattern("\\{[^{}\\s]{1,10}}");
        assertThat(r.inline()).containsOnlyKeys("system-order-paid-header", "system-wave-sky", "system-order-paid-cover",
                "system-prereg-village", "system-footer-logo");
        r.inline().values().forEach(img -> assertThat(img.bytes()).isNotEmpty());

        Map<String, String> noDiscount = new java.util.HashMap<>(k.samples());
        noDiscount.put("할인", "");
        assertThat(SystemMailHtml.render(k, SystemMailSlots.defaults(k), noDiscount, null, false).html()).doesNotContain("사전 신청 할인");
        assertThat(SystemMailTemplates.html(k, k.defaultSubject(), SystemMailSlots.defaults(k), noDiscount, null, false).text().body())
                .doesNotContain("사전 신청 할인").doesNotContain("실물 모험책:").contains("결제 금액: 19,900원");

        Map<String, String> premium = new java.util.HashMap<>(k.samples());
        premium.put("상품", "프리미엄");
        premium.put("실물책", "지우 · 1권");
        String html = SystemMailHtml.render(k, SystemMailSlots.defaults(k), premium, "PREMIUM", false).html();
        assertThat(html).contains("프리미엄").contains("실물 모험책").contains("지우 · 1권").contains("실물 모험책 배송");
    }

    @Test
    void purchaseGuideFollowsTheChosenProduct() {
        SystemMail k = SystemMail.WINTER_PURCHASE_GUIDE;
        Map<String, String> v = new java.util.HashMap<>(k.samples());
        v.put("링크", "https://q.test/winter?step=buy");
        v.put("수신거부", "https://q.test/winter?view=me");
        SystemMailHtml.Rendered basic = SystemMailHtml.render(k, SystemMailSlots.defaults(k), v, "BASIC", true);
        assertThat(basic.html()).contains("기본형").contains("19,900원").contains("일반 구매가 24,900원에서 5,000원 할인")
                .contains("href=\"https://q.test/winter?step=buy\"").contains("href=\"https://q.test/winter?view=me\"")
                .contains("STEP").contains("모험 1·2·3 활동").doesNotContain("맞춤 PDF").doesNotContain(AdminMailRenderer.SENDER_LINE)
                .doesNotContainPattern("\\{[^{}\\s]{1,10}}");
        assertThat(basic.inline()).containsKeys("system-purchase-guide-header", "system-purchase-guide-village",
                "system-icon-arrow", "system-icon-arrow-down", "system-icon-check", "system-guide-ticket-notch",
                "system-guide-flake-36", "system-guide-flake-30", "system-guide-flake-24", "system-guide-flake-20");
        // 시안 티켓: 절취선 띠 하나, 눈송이 다섯(36은 위·아래 두 번)
        assertThat(basic.html().split("cid:system-guide-ticket-notch", -1)).hasSize(2);
        assertThat(basic.html().split("cid:system-guide-flake-", -1)).hasSize(6);
        basic.inline().values().forEach(img -> assertThat(img.bytes()).isNotEmpty());

        v.put("가격", "49,900원");
        String premium = SystemMailHtml.render(k, SystemMailSlots.defaults(k), v, "PREMIUM", true).html();
        assertThat(premium).contains("프리미엄").contains("49,900원").contains("10,000원 할인").contains("모험 1·2·3 활동")
                .contains("맞춤 PDF").contains("실물 모험책");
    }
}
