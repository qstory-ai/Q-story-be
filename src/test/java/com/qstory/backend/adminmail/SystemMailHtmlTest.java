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
}
