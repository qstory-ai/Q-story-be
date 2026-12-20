package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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
    private static final String BENEFIT = "미리 신청하면 1월 4일부터 4주 이용권을 할인가로 구매할 수 있어요. 신청할 때는 결제하지 않아요.";
    private static final String PROGRAM_BUTTON = "4주 프로그램과 할인 혜택 보기";
    private static final String BUSINESS = "큐스토리 | qstoryai@gmail.com";

    /** 기본판, Winter 예고 단계, Winter 신청 단계. */
    enum Edition {
        BASIC, TEASER, PRESALE;

        MailEvent.Slot slot() {
            return switch (this) {
                case BASIC -> null;
                case TEASER -> MailEventFixtures.teaser();
                case PRESALE -> MailEventFixtures.presale();
            };
        }
    }

    private static WelcomeMailRenderer.Rendered render(Edition e) {
        return WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, e.slot(), "지우");
    }

    @Test
    void defaultsAreValid() {
        WelcomeContent.DEFAULTS.validate();
    }

    @ParameterizedTest
    @EnumSource(Edition.class)
    void everyCidHasAnImageFile(Edition e) {
        var mail = render(e);
        Matcher m = Pattern.compile("cid:([a-z-]+)").matcher(mail.html());
        var images = WelcomeMailImages.inline(mail.imageIds());
        while (m.find()) assertThat(images).containsKey(m.group(1));
        images.values().forEach(i -> assertThat(i.bytes()).isNotEmpty());
    }

    @ParameterizedTest
    @EnumSource(Edition.class)
    void everyEditionHasCommonCopy(Edition e) {
        var mail = render(e);
        assertThat(mail.subject()).endsWith(SUBJECT);
        assertThat(mail.html()).contains("보호자님, 반갑습니다.").contains("우리 아이 서재, 이렇게 이용해 보세요.")
                .contains("《나 대신 좀 자 줘!》와 《헨젤과 그레텔》을 추가 결제 없이").contains("우리 아이 서재로 가기 →").contains(LIBRARY)
                .contains("아이가 남긴 말로 대화를 이어 가요.").contains("“그럼 우리 집에 도착하면 누구를 배에 태워 줄까?”")
                .contains("로봇 만들기").contains("꼬마 기자단").contains("동화작가")
                .contains("이 메일에 편하게 답장해 주세요.").contains("Q-Story 대표 강지명 드림")
                // #321 초안의 회원 전용 할인 홍보 문구는 어느 판에도 없다.
                .doesNotContain("할인된 가격").doesNotContain("회원 전용 할인");
        assertThat(mail.text()).doesNotContain("**");
    }

    @Test
    void teaserPhaseIsAdWithPresaleStartAndNoButton() {
        var mail = render(Edition.TEASER);
        assertThat(mail.subject()).isEqualTo("(광고) " + SUBJECT);
        assertThat(mail.html()).contains(WINTER).contains("“오늘은 무슨 책 읽지?”<br>“다 읽고 나면 뭘 해 주지?”")
                .contains("큐돌이와 새 그림책을 읽어요.").contains("세상에 한 권뿐인 우리 아이의 그림책").contains(PRE).contains(BENEFIT)
                .doesNotContain(OPEN).doesNotContain(PROGRAM_BUTTON).doesNotContain(PROGRAM)
                .contains("광고 메일 수신 거부").contains("href=\"https://demo.qstory.ai.kr/login?next=/mypage\"").contains(BUSINESS);
        assertThat(mail.imageIds()).contains("snow");
        assertThat(mail.text()).contains(WINTER).contains("월  큐돌이와 새 그림책을 읽어요.").contains(PRE).contains(BENEFIT)
                .contains("수신 거부").contains(BUSINESS).doesNotContain(PROGRAM_BUTTON);
    }

    @Test
    void presalePhaseIsAdWithDeadlineAndButton() {
        var mail = render(Edition.PRESALE);
        assertThat(mail.subject()).isEqualTo("(광고) " + SUBJECT);
        assertThat(mail.html()).contains(WINTER).contains(OPEN).contains(BENEFIT)
                .contains(PROGRAM_BUTTON).contains(PROGRAM).doesNotContain(PRE)
                .contains("광고 메일 수신 거부").contains(BUSINESS);
        assertThat(mail.text()).contains(OPEN).contains(PROGRAM_BUTTON + " →: https://demo.qstory.ai.kr/login?next=/\n");
    }

    @Test
    void basicHasNoAdAtAll() {
        var mail = render(Edition.BASIC);
        assertThat(mail.subject()).isEqualTo(SUBJECT);
        assertThat(mail.html()).doesNotContain("광고").doesNotContain("모험대").doesNotContain("사전 신청").doesNotContain("할인")
                .doesNotContain("4주 이용권").doesNotContain("수신 거부").doesNotContain(BUSINESS).doesNotContain("cid:welcome-snow")
                .doesNotContain(PROGRAM).contains("Q-Story 회원께 보내드리는 서비스 안내 메일이에요.");
        assertThat(mail.imageIds()).doesNotContain("snow");
        assertThat(mail.text()).doesNotContain("광고").doesNotContain("모험대").doesNotContain("수신 거부").doesNotContain(BUSINESS);
    }

    @Test
    void anyEventRendersWithoutCodeChanges() {
        var start = MailEventFixtures.kst("2027-07-01T00:00:00");
        var summer = new MailEvent(null, "summer-2027-1", "여름 모험대", true, start, MailEventFixtures.kst("2027-08-01T00:00:00"),
                new MailEvent.Block("여름방학 모험대 · 6~8세", "여름에도 {이름}과 함께", "여름 본문", List.of(new MailEvent.ScheduleItem("1주", "바다 동화")),
                        "", ""),
                List.of(new MailEvent.Phase("모집", start, null, "", "", "")), null, null);
        var mail = WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, new MailEvent.Slot(summer, 0), "지우");
        assertThat(mail.subject()).startsWith("(광고) ");
        assertThat(mail.html()).contains("여름방학 모험대 · 6~8세").contains("여름에도 지우과 함께").contains("1주").contains("바다 동화")
                .doesNotContain("겨울방학").doesNotContain("cid:welcome-snow")
                // 단계 안내도 버튼도 없으면 구분선도 넣지 않는다.
                .doesNotContain("#d5e0f8");
        assertThat(mail.imageIds()).doesNotContain("snow");
    }

    @Test
    void eventBlockRendersAloneForFutureCampaignMails() {
        var slot = MailEventFixtures.presale();
        String html = EventBlockRenderer.html(slot.event().block(), slot.phase(), "지우");
        assertThat(html).startsWith("<table").contains(WINTER).contains(OPEN).contains(PROGRAM_BUTTON)
                .doesNotContain("광고").doesNotContain("<html").doesNotContain("수신 거부");
        assertThat(EventBlockRenderer.imageIds(slot.event().block())).containsExactly("snow");
    }

    @Test
    void operatorTextIsEscapedAndNameReplaced() {
        var c = WelcomeContent.fill(Map.of("greetingTitle", "{이름}님 <b>안녕</b>", "intro", "첫 문단\n\n둘째 **강조** 문단"));
        var html = WelcomeMailRenderer.render(c, null, "민지").html();
        assertThat(html).contains("민지님 &lt;b&gt;안녕&lt;/b&gt;").doesNotContain("<b>안녕")
                .contains("둘째 <strong style=\"color:#6a4ee0;font-weight:800\">강조</strong> 문단");
    }

    @Test
    void oldWinterAndPromoKeysAreDropped() {
        var c = WelcomeContent.fill(Map.of("winterEnabled", true, "winterTitle", "옛 Winter", "promoBody", "옛 할인"));
        assertThat(c.asMap()).doesNotContainKeys("winterEnabled", "winterTitle", "promoBody");
        assertThat(WelcomeMailRenderer.render(c, null, "a").html()).doesNotContain("옛 Winter").doesNotContain("옛 할인");
    }

    @ParameterizedTest
    @EnumSource(Edition.class)
    void layoutIsTableBasedWithoutStyleBlocks(Edition e) {
        var html = render(e).html();
        assertThat(html).contains("role=\"presentation\"").doesNotContain("<style").doesNotContain("<script")
                .doesNotContain("display:flex").doesNotContain("display:grid");
    }

    @Test
    void extraBlocksGoBetweenSectionsOnlyWhenFilled() {
        var empty = WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, null, "지우");
        var c = WelcomeContent.fill(Map.of(
                "blockTop", "[사진:aaaa1111 50%]",
                "blockAfterReport", "리포트 다음 글\n\n[사진:bbbb2222 왼쪽]",
                "blockAfterClosing", "추신 {이름}님"));
        c.validate();
        var mail = WelcomeMailRenderer.render(c, null, "지우");
        assertThat(mail.html()).containsSubsequence("cid:photo-aaaa1111", c.greetingTitle().substring(0, 3),
                c.reportTitle().substring(0, 3), "리포트 다음 글", "cid:photo-bbbb2222", c.worksTitle().substring(0, 3),
                c.signature().substring(0, 5), "추신 지우님");
        assertThat(mail.photoKeys()).containsExactly("aaaa1111", "bbbb2222");
        assertThat(mail.html().length()).isGreaterThan(empty.html().length());
        assertThat(mail.text()).contains("리포트 다음 글").contains("추신 지우님").doesNotContain("사진:");
    }

    @Test
    void extraBlocksAreCheckedLikeBodies() {
        var c = WelcomeContent.fill(Map.of("blockAfterWorks", "[사진:abc]"));
        org.assertj.core.api.Assertions.assertThatThrownBy(c::validate)
                .isInstanceOf(com.qstory.backend.common.error.ApiException.class)
                .hasMessageContaining("작품 섹션 아래 추가 칸");
    }

    @Test
    void newBlocksSitNearTitlesAndSignature() {
        var c = WelcomeContent.fill(Map.of(
                "blockAfterLogo", "로고 아래 글",
                "blockAfterBenefitsTitle", "혜택 제목 아래 글",
                "blockAfterEvent", "이벤트 아래 글",
                "blockBeforeClosing", "마무리 위 글",
                "blockBeforeSignature", "[사진:aaaa1111 왼쪽 30%]"));
        c.validate();
        var basic = WelcomeMailRenderer.render(c, null, "지우");
        assertThat(basic.html()).containsSubsequence("로고 아래 글", "cid:welcome-hero", "혜택 제목 아래 글", c.libraryTitle().substring(0, 4),
                "마무리 위 글", c.closingTitle().substring(0, 4), "cid:photo-aaaa1111", c.signature().substring(0, 5))
                .doesNotContain("이벤트 아래 글");
        assertThat(basic.text()).containsSubsequence("로고 아래 글", "혜택 제목 아래 글", "마무리 위 글").doesNotContain("이벤트 아래 글");
        var ad = WelcomeMailRenderer.render(c, MailEventFixtures.presale(), "지우");
        assertThat(ad.html()).containsSubsequence(PROGRAM_BUTTON, "이벤트 아래 글", "마무리 위 글");
        assertThat(ad.text()).containsSubsequence("이벤트 아래 글", "마무리 위 글");
    }

    @Test
    void previewMarksEveryBodyAndEmptyBlockButSentMailHasNone() {
        var preview = WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, null, "지우", true);
        assertThat(preview.html()).containsSubsequence("data-qs-gap=\"blockAfterLogo:0\"", "data-qs-gap=\"blockTop:0\"",
                "data-qs-gap=\"intro:0\"", "data-qs-gap=\"blockAfterGreeting:0\"", "data-qs-gap=\"blockAfterBenefitsTitle:0\"",
                "data-qs-gap=\"libraryBody:0\"", "data-qs-gap=\"reportBody:0\"", "data-qs-gap=\"worksBody:0\"",
                "data-qs-gap=\"blockBeforeClosing:0\"", "data-qs-gap=\"closingBody:0\"", "data-qs-gap=\"blockBeforeSignature:0\"",
                "data-qs-gap=\"blockAfterClosing:0\"").doesNotContain("blockAfterEvent");
        assertThat(WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, MailEventFixtures.presale(), "지우", true).html())
                .contains("data-qs-gap=\"blockAfterEvent:0\"");
        for (Edition e : Edition.values()) assertThat(render(e).html()).doesNotContain("data-qs");
    }
}
