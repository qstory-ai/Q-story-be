package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SystemMailHtmlTest {

    @Test
    void codeMailShowsTheCodeAndMinutes() {
        SystemMailHtml.Rendered r = SystemMailHtml.code(SystemMailHtml.CodeKind.SIGNUP, "123456", 10);
        assertThat(r.html()).contains(">123456<").contains("10분 안에 입력해 주세요").contains("인증번호예요")
                .contains("cid:system-logo");
        assertThat(r.inline()).containsOnlyKeys("system-logo");
        assertThat(r.inline().get("system-logo").bytes()).isNotEmpty();
    }

    @Test
    void valuesAreEscaped() {
        SystemMailHtml.Rendered code = SystemMailHtml.code(SystemMailHtml.CodeKind.WINTER_PREREG, "<b>1&2</b>", 5);
        assertThat(code.html()).contains("&lt;b&gt;1&amp;2&lt;/b&gt;").doesNotContain("<b>1");

        SystemMailHtml.Rendered done = SystemMailHtml.preregConfirmed("x\"><script>@a.co", "BASIC", true,
                "https://q.test/winter?view=me&a=\"1\"");
        assertThat(done.html()).contains("x&quot;&gt;&lt;script&gt;@a.co").doesNotContain("<script>")
                .contains("href=\"https://q.test/winter?view=me&amp;a=&quot;1&quot;\"");
    }

    @Test
    void confirmedShowsOnlyTheChosenProductPrice() {
        String basic = SystemMailHtml.preregConfirmed("p@a.co", "BASIC", true, "https://q.test/winter?view=me").html();
        assertThat(basic).contains("기본형 19,900원").contains("정가 24,900원").doesNotContain("49,900").contains(">받기<");

        String undecided = SystemMailHtml.preregConfirmed("p@a.co", "UNDECIDED", false, "https://q.test/winter?view=me").html();
        assertThat(undecided).contains("기본형 19,900원").contains("프리미엄 49,900원").contains(">받지 않기<")
                .contains("오늘 결제한 금액").contains(">0원<").doesNotContain("16,900").doesNotContain("실물책");
    }
}
