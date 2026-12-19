package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class WelcomeMailRendererTest {

    private static final String SUBJECT = "[Q-Story] 가입을 환영해요! 우리 아이 서재가 열렸어요 📚";
    private static final String LIBRARY = "href=\"https://demo.qstory.ai.kr/login?next=/library\"";
    private static final String PROGRAM = "href=\"https://demo.qstory.ai.kr/login?next=/\"";
    private static final String WINTER = "겨울방학 그림책 모험대 1기 · 5~7세";
    private static final String PRE = "12월 28일, 회원 홈에서 사전 신청을 시작해요.";
    private static final String OPEN = "1월 3일까지 사전 신청을 받아요.";
    private static final String PROGRAM_BUTTON = "4주 프로그램과 할인 혜택 보기";
    private static final String BUSINESS = "큐스토리 | qstoryai@gmail.com";

    private static WelcomeMailRenderer.Rendered render(WelcomeVariant v) {
        return WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, v, "지우");
    }

    @Test
    void defaultsAreValid() {
        WelcomeContent.DEFAULTS.validate();
    }

    @ParameterizedTest
    @EnumSource(WelcomeVariant.class)
    void everyCidHasAnImageFile(WelcomeVariant v) {
        var mail = render(v);
        Matcher m = Pattern.compile("cid:([a-z-]+)").matcher(mail.html());
        var images = WelcomeMailImages.inline(mail.imageIds());
        while (m.find()) assertThat(images).containsKey(m.group(1));
        images.values().forEach(i -> assertThat(i.bytes()).isNotEmpty());
    }

    @ParameterizedTest
    @EnumSource(WelcomeVariant.class)
    void everyVariantHasCommonCopyAndNoSignupDiscount(WelcomeVariant v) {
        var mail = render(v);
        assertThat(mail.subject()).endsWith(SUBJECT);
        assertThat(mail.html()).contains("보호자님, 반갑습니다.").contains("우리 아이 서재, 이렇게 이용해 보세요.")
                .contains("《나 대신 좀 자 줘!》와 《헨젤과 그레텔》을 추가 결제 없이").contains("우리 아이 서재로 가기 →").contains(LIBRARY)
                .contains("아이가 남긴 말로 대화를 이어 가요.").contains("“그럼 우리 집에 도착하면 누구를 배에 태워 줄까?”")
                .contains("로봇 만들기").contains("꼬마 기자단").contains("동화작가")
                .contains("이 메일에 편하게 답장해 주세요.").contains("Q-Story 대표 강지명 드림")
                // 가입만으로 Winter 할인을 주지 않는다. 옛 초안의 4주 이용권 할인 문구는 어느 판에도 없다.
                .doesNotContain("4주 이용권").doesNotContain("할인가").doesNotContain("할인된 가격").doesNotContain("회원 전용 할인");
        assertThat(mail.text()).doesNotContain("4주 이용권").doesNotContain("**");
    }

    @Test
    void variantOneIsAdWithPresaleStartAndNoProgramButton() {
        var mail = render(WelcomeVariant.BEFORE_PRESALE);
        assertThat(mail.subject()).isEqualTo("(광고) " + SUBJECT);
        assertThat(mail.html()).contains(WINTER).contains("“오늘은 무슨 책 읽지?”<br>“다 읽고 나면 뭘 해 주지?”")
                .contains("세상에 한 권뿐인 우리 아이의 그림책").contains(PRE).contains("신청할 때는 결제하지 않아요.")
                .doesNotContain(OPEN).doesNotContain(PROGRAM_BUTTON).doesNotContain(PROGRAM)
                .contains("광고 메일 수신 거부").contains("href=\"https://demo.qstory.ai.kr/login?next=/mypage\"").contains(BUSINESS);
        assertThat(mail.imageIds()).contains("snow");
        assertThat(mail.text()).contains(WINTER).contains(PRE).contains("수신 거부").contains(BUSINESS).doesNotContain(PROGRAM_BUTTON);
    }

    @Test
    void variantTwoIsAdWithDeadlineAndProgramButton() {
        var mail = render(WelcomeVariant.PRESALE_OPEN);
        assertThat(mail.subject()).isEqualTo("(광고) " + SUBJECT);
        assertThat(mail.html()).contains(WINTER).contains(OPEN).contains("신청할 때는 결제하지 않아요.")
                .contains(PROGRAM_BUTTON).contains(PROGRAM).doesNotContain(PRE)
                .contains("광고 메일 수신 거부").contains(BUSINESS);
        assertThat(mail.text()).contains(OPEN).contains(PROGRAM_BUTTON + " →: https://demo.qstory.ai.kr/login?next=/\n");
    }

    @Test
    void variantThreeHasNoAdAtAll() {
        var mail = render(WelcomeVariant.BASIC);
        assertThat(mail.subject()).isEqualTo(SUBJECT);
        assertThat(mail.html()).doesNotContain("광고").doesNotContain("모험대").doesNotContain("사전 신청").doesNotContain("할인")
                .doesNotContain("수신 거부").doesNotContain(BUSINESS).doesNotContain("cid:welcome-snow").doesNotContain(PROGRAM)
                .contains("Q-Story 회원께 보내드리는 서비스 안내 메일이에요.");
        assertThat(mail.imageIds()).doesNotContain("snow");
        assertThat(mail.text()).doesNotContain("광고").doesNotContain("모험대").doesNotContain("수신 거부").doesNotContain(BUSINESS);
    }

    @Test
    void programButtonUrlIsEditable() {
        var c = WelcomeContent.fill(Map.of("winterButtonUrl", "https://demo.qstory.ai.kr/winter"));
        c.validate();
        assertThat(WelcomeMailRenderer.render(c, WelcomeVariant.PRESALE_OPEN, "a").html())
                .contains("href=\"https://demo.qstory.ai.kr/winter\"");
        assertThatThrownBy(() -> WelcomeContent.fill(Map.of("winterButtonUrl", "javascript:alert(1)")).validate())
                .hasMessageContaining("프로그램 버튼 링크");
    }

    @Test
    void winterFieldsOptionalWhenWinterOff() {
        WelcomeContent.fill(Map.of("winterEnabled", false, "winterBody", "", "winterButtonUrl", "")).validate();
        assertThatThrownBy(() -> WelcomeContent.fill(Map.of("winterBody", " ")).validate()).hasMessageContaining("Winter 안내 본문");
    }

    @Test
    void operatorTextIsEscapedAndNameReplaced() {
        var c = WelcomeContent.fill(Map.of("greetingTitle", "{이름}님 <b>안녕</b>", "intro", "첫 문단\n\n둘째 **강조** 문단"));
        var html = WelcomeMailRenderer.render(c, WelcomeVariant.BASIC, "민지").html();
        assertThat(html).contains("민지님 &lt;b&gt;안녕&lt;/b&gt;").doesNotContain("<b>안녕")
                .contains("둘째 <strong style=\"color:#6a4ee0;font-weight:800\">강조</strong> 문단");
    }

    @ParameterizedTest
    @EnumSource(WelcomeVariant.class)
    void layoutIsTableBasedWithoutStyleBlocks(WelcomeVariant v) {
        var html = render(v).html();
        assertThat(html).contains("role=\"presentation\"").doesNotContain("<style").doesNotContain("<script")
                .doesNotContain("display:flex").doesNotContain("display:grid");
    }
}
