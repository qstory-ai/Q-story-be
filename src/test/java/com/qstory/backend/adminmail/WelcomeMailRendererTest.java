package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class WelcomeMailRendererTest {

    @Test
    void defaultsAreValid() {
        WelcomeContent.DEFAULTS.validate();
    }

    @Test
    void everyCidHasAnImageFile() {
        var mail = WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, true, "지우");
        Matcher m = Pattern.compile("cid:([a-z-]+)").matcher(mail.html());
        var images = WelcomeMailImages.inline(mail.imageIds());
        while (m.find()) assertThat(images).containsKey(m.group(1));
        images.values().forEach(i -> assertThat(i.bytes()).isNotEmpty());
    }

    @Test
    void marketingVersionHasAdPrefixPromoAndUnsubscribe() {
        var mail = WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, true, "지우");
        assertThat(mail.subject()).startsWith("(광고) [Q-Story] 가입을 환영해요!");
        assertThat(mail.html()).contains("회원 전용 할인 혜택").contains("광고 메일 수신 거부")
                .contains("href=\"https://demo.qstory.ai.kr/login?next=/mypage\"")
                .contains("href=\"https://demo.qstory.ai.kr/login?next=/library\"")
                .contains("<strong style=\"color:#2a4cb4;font-weight:800\">12월 28일</strong>");
        assertThat(mail.text()).contains("수신 거부").contains("회원 전용 할인 혜택").doesNotContain("**");
    }

    @Test
    void serviceVersionDropsPromoAndAdMarks() {
        var mail = WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, false, "지우");
        assertThat(mail.subject()).doesNotContain("광고");
        assertThat(mail.html()).doesNotContain("할인").doesNotContain("수신 거부").doesNotContain("cid:welcome-snow");
        assertThat(mail.imageIds()).doesNotContain("snow");
    }

    @Test
    void promoCanBeTurnedOffForMarketingToo() {
        var c = WelcomeContent.fill(Map.of("promoEnabled", false));
        assertThat(WelcomeMailRenderer.render(c, true, "a").html()).doesNotContain("회원 전용 할인 혜택").contains("수신 거부");
    }

    @Test
    void operatorTextIsEscapedAndNameReplaced() {
        var c = WelcomeContent.fill(Map.of("greetingTitle", "{이름}님 <b>안녕</b>", "intro", "첫 문단\n\n둘째 **강조** 문단"));
        var html = WelcomeMailRenderer.render(c, false, "민지").html();
        assertThat(html).contains("민지님 &lt;b&gt;안녕&lt;/b&gt;").doesNotContain("<b>안녕")
                .contains("둘째 <strong style=\"color:#6a4ee0;font-weight:800\">강조</strong> 문단");
    }

    @Test
    void layoutIsTableBasedWithoutStyleBlocks() {
        var html = WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, true, "a").html();
        assertThat(html).contains("role=\"presentation\"").doesNotContain("<style").doesNotContain("<script")
                .doesNotContain("display:flex").doesNotContain("display:grid");
    }
}
