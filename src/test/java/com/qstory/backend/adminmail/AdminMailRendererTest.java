package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AdminMailRendererTest {

    @Test
    void marketingMailGetsAdPrefixAndUnsubscribeFooter() {
        var mail = AdminMailRenderer.render(MailAudience.MARKETING, "{이름}님 겨울방학 소식", "안녕하세요 {이름}님", "민지", false);
        assertThat(mail.subject()).isEqualTo("(광고) 민지님 겨울방학 소식");
        assertThat(mail.text()).startsWith("안녕하세요 민지님").contains("마케팅 알림을 꺼 주세요").contains("qstoryai@gmail.com");
        assertThat(mail.html()).contains("마케팅 알림을 꺼 주세요").doesNotContain("cid:");
    }

    @Test
    void adPrefixIsNotDoubled() {
        assertThat(AdminMailRenderer.render(MailAudience.MARKETING, "(광고) 소식", "본문", "a", false).subject())
                .isEqualTo("(광고) 소식");
    }

    @Test
    void serviceMailHasNoAdPrefix() {
        var mail = AdminMailRenderer.render(MailAudience.ALL, "점검 안내", "본문", null, true);
        assertThat(mail.subject()).isEqualTo("점검 안내");
        assertThat(mail.text()).contains("서비스 안내 메일").doesNotContain("마케팅");
        assertThat(mail.html()).contains("cid:" + AdminMailRenderer.IMAGE_CID);
    }

    @Test
    void missingNameFallsBackToMember() {
        assertThat(AdminMailRenderer.render(MailAudience.ALL, "제목", "{이름}님", " ", false).text()).startsWith("회원님");
    }

    @Test
    void bodyIsEscapedAndLinksAndLineBreaksKept() {
        var mail = AdminMailRenderer.render(MailAudience.ALL, "제목",
                "<script>x</script>\n둘째 줄\n\n새 문단 https://qstory.ai.kr/a?b=1&c=2", "a", false);
        assertThat(mail.html()).doesNotContain("<script>").contains("&lt;script&gt;")
                .contains("둘째 줄")
                .contains("<br>")
                .contains("<a href=\"https://qstory.ai.kr/a?b=1&amp;c=2\"");
        assertThat(mail.html().split("<p ").length - 1).isEqualTo(2);
    }
    @Test
    void winterPreregMailIsAdWithOwnFooter() {
        var mail = AdminMailRenderer.render(MailAudience.WINTER_PREREG_PURCHASE, "모험대 구매가 열렸어요", "{이름}님 안녕하세요", null, false);
        assertThat(mail.subject()).isEqualTo("(광고) 모험대 구매가 열렸어요");
        assertThat(mail.text()).startsWith("회원님 안녕하세요").contains("사전 신청 때 구매 안내 받기(광고성 정보 수신)")
                .doesNotContain("마케팅 알림").doesNotContain("서비스 안내 메일");
        assertThat(mail.html()).contains("수신 거부 링크를 누르거나").contains("사전 신청과 할인은 그대로예요");
    }
    @Test
    void prereg_open_mail_is_ad_with_marketing_footer() {
        var mail = AdminMailRenderer.render(MailAudience.MARKETING_NOT_PREREG, "모험대 사전 신청이 열렸어요", "{이름}님", "보호자", false);
        assertThat(mail.subject()).isEqualTo("(광고) 모험대 사전 신청이 열렸어요");
        assertThat(mail.text()).contains("광고성 정보 수신").contains("마케팅 알림을 꺼 주세요");
    }
}
