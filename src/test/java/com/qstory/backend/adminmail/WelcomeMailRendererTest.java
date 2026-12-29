package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    private static final String PROGRAM = "href=\"https://demo.qstory.ai.kr/winter?from=email\"";
    private static final String WINTER = "겨울방학 그림책 모험대 1기 · 4~9세";
    /** 티켓 제목. HTML에서는 날짜가 노란 굵은 글씨이고 시안대로 줄이 바뀐다. */
    private static final String PRE = "사전 신청을 시작해요.";
    private static final String PRE_TEXT = "12월 28일, 회원 홈에서\n사전 신청을 시작해요.";
    /** 사전 신청 단계 티켓 제목(199). */
    private static final String OPEN = "지금 사전 신청하면";
    private static final String OPEN_TEXT = "지금 사전 신청하면\n최대 10,000원 할인돼요.";
    /** 사전 신청 단계 티켓 안 안내(199). */
    private static final String PRESALE_NOTE = "사전 신청을 놓쳐도 1월 이용권은<br>1월 11일까지 일반가로 구매할 수 있어요.";
    private static final String BADGE = "1월 3일까지 사전 신청하면 최대 10,000원 할인!";
    private static final String BENEFIT = "사전 신청 시, 1월 4일부터 4주 이용권을<br>할인가로 구매할 수 있어요.";
    private static final String BENEFIT_TEXT = "사전 신청 시, 1월 4일부터 4주 이용권을\n할인가로 구매할 수 있어요.";
    /** 이벤트 섹션(04)에만 쓰는 시안 그림. */
    private static final List<String> EVENT_IMAGES = List.of("winter-photo", "week-flake", "week-trees", "week-top",
            "ticket-flake-white-l", "ticket-flake-white-r", "ticket-notch");
    /** 가격표가 있는 단계(사전 신청)에만 붙는 화살표 그림. */
    private static final String PRICE_ARROW = "price-arrow";
    private static final String PROGRAM_BUTTON = "사전 신청하러 가기";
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
        assertThat(mail.html()).contains("보호자님, 반갑습니다 😊").doesNotContain("💜").contains("우리 아이 서재,<br>이렇게 이용해 보세요.")
                .contains("《헨젤과 그레텔》</strong>을<br>추가 결제 없이 자유롭게").contains("우리 아이 서재로 가기 →").contains(LIBRARY)
                .contains("아이가 남긴 말로<br>대화를 이어 가요.").contains("“왜 멋진 종이 배를 타고<br>우리 집으로 가고 싶었어?”")
                .contains("로봇 만들기").contains("꼬마 기자단").contains("동화작가")
                .contains("이 메일에 편하게 답장해 주세요.").contains("Q-Story 대표 강지명 드림")
                .contains("cid:welcome-hero").doesNotContain("cid:welcome-closing-top").contains("cid:welcome-footer-logo")
                // #321 초안의 회원 전용 할인 홍보 문구는 어느 판에도 없다.
                .doesNotContain("할인된 가격").doesNotContain("회원 전용 할인");
        assertThat(mail.text()).doesNotContain("**");
    }

    @Test
    void teaserPhaseIsAdWithPresaleStartAndNoButton() {
        var mail = render(Edition.TEASER);
        assertThat(mail.subject()).isEqualTo("(광고) " + SUBJECT);
        // 제목은 줄마다 말풍선 하나다.
        assertThat(mail.html()).contains(WINTER).contains(">“오늘은 무슨 책 읽지?”</td>").contains(">“다 읽고 나면 뭘 해 주지?”</td>")
                .contains("큐돌이와 새 그림책을 읽어요.").contains("세상에 한 권뿐인 우리 아이의 그림책").contains(PRE).contains(BENEFIT)
                .contains("<strong style=\"color:#6340c0;font-weight:800;font-size:48px;line-height:68px;letter-spacing:-1px\">12월 28일</strong>")
                .doesNotContain(OPEN).doesNotContain(PROGRAM_BUTTON).doesNotContain(PROGRAM)
                .contains("광고 메일 수신 거부").contains("href=\"https://demo.qstory.ai.kr/login?next=/mypage\"")
                // HTML 꼬리말은 시안대로 로고, 안내 한 줄, 수신 거부 링크뿐이다. 사업자 정보와 알림 설정 안내는 글자 본문에만 있다.
                .doesNotContain(BUSINESS).doesNotContain("알림 설정");
        assertThat(mail.imageIds()).containsAll(EVENT_IMAGES).contains("wave-sky").contains("wave-night").doesNotContain(PRICE_ARROW)
                .doesNotContain("wave-white");
        assertThat(mail.html()).doesNotContain(BADGE).doesNotContain("19,900원");
        assertThat(mail.text()).contains(WINTER).contains("1  큐돌이와 새 그림책을 읽어요.").contains(PRE_TEXT).contains(BENEFIT_TEXT)
                .contains("수신 거부").contains(BUSINESS).doesNotContain(PROGRAM_BUTTON);
    }

    @Test
    void presalePhaseIsAdWithDeadlineAndButton() {
        var mail = render(Edition.PRESALE);
        assertThat(mail.subject()).isEqualTo("(광고) " + SUBJECT);
        // 분홍 강조 한 줄 → 소개 버튼 → 목록 → 티켓 제목 → 가격표 → 기간 → 안내 → 티켓 버튼 순서다(MAIL-02 04).
        assertThat(mail.html()).containsSubsequence(WINTER, BADGE, PROGRAM_BUTTON, "큐돌이와 새 그림책을 읽어요.", OPEN,
                        "기본형", "5,000원 할인", "24,900원", "cid:welcome-price-arrow", "19,900원", "프리미엄", "49,900원",
                        "사전 신청 기간", "12월 28일~1월 3일", "1월 이용권 구매 기간", "1월 11일까지", PRESALE_NOTE, PROGRAM_BUTTON)
                .contains(PROGRAM).doesNotContain(PRE).doesNotContain(BENEFIT)
                .contains("광고 메일 수신 거부").doesNotContain(BUSINESS);
        assertThat(mail.imageIds()).containsAll(EVENT_IMAGES).contains(PRICE_ARROW).contains("wave-night");
        assertThat(mail.text()).contains(BADGE).contains(OPEN_TEXT).contains("- 기본형 (5,000원 할인): 24,900원 → 19,900원\n")
                .contains("- 사전 신청 기간: 12월 28일~1월 3일\n")
                .contains(PROGRAM_BUTTON + " →: https://demo.qstory.ai.kr/winter?from=email\n");
    }

    @Test
    void basicHasNoAdAtAll() {
        var mail = render(Edition.BASIC);
        assertThat(mail.subject()).isEqualTo(SUBJECT);
        assertThat(mail.html()).doesNotContain("광고").doesNotContain("모험대").doesNotContain("사전 신청").doesNotContain("할인")
                .doesNotContain("4주 이용권").doesNotContain("수신 거부").doesNotContain(BUSINESS).doesNotContain("cid:welcome-winter-photo")
                .doesNotContain(PROGRAM).contains("Q-Story 회원께 보내드리는 서비스 안내 메일이에요.");
        // 이벤트 섹션이 없으니 놀이방 그림 아래 물결이 흰 바탕으로 바로 이어진다.
        assertThat(mail.imageIds()).doesNotContainAnyElementsOf(EVENT_IMAGES).contains("wave-white").doesNotContain("wave-sky");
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
                .doesNotContain("겨울방학").doesNotContain("cid:welcome-winter-photo")
                // 단계 안내도 버튼도 없으면 티켓을 넣지 않는다. 맺음 본문이 없으면 "4주 뒤" 카드도 없다.
                .doesNotContain("cid:welcome-ticket-notch").doesNotContain("cid:welcome-week-top");
        assertThat(mail.imageIds()).doesNotContain("winter-photo").contains("wave-night");
    }

    @Test
    void eventBlockRendersAloneForFutureCampaignMails() {
        var slot = MailEventFixtures.presale();
        String html = EventBlockRenderer.html(slot.event().block(), slot.phase(), "지우");
        assertThat(html).startsWith("<table").contains(WINTER).contains(OPEN).contains(PROGRAM_BUTTON)
                .doesNotContain("광고").doesNotContain("<html").doesNotContain("수신 거부");
        assertThat(EventBlockRenderer.imageIds(slot.event().block(), slot.phase())).containsExactlyInAnyOrderElementsOf(
                java.util.stream.Stream.concat(EVENT_IMAGES.stream(), java.util.stream.Stream.of(PRICE_ARROW)).toList());
    }

    @Test
    void operatorTextIsEscapedAndNameReplaced() {
        var c = WelcomeContent.fill(Map.of("greetingTitle", "{이름}님 <b>안녕</b>", "intro", "첫 문단\n\n둘째 **강조** 문단"));
        var html = WelcomeMailRenderer.render(c, null, "민지").html();
        assertThat(html).contains("민지님 &lt;b&gt;안녕&lt;/b&gt;").doesNotContain("<b>안녕")
                .contains("둘째 <strong style=\"color:#5a5062;font-weight:800\">강조</strong> 문단");
    }

    @Test
    void greetingFollowsFigmaOrderAndStyles() {
        var mail = WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, null, "지우");
        // 제목 → 인사 본문 → 인사 그림 → 그림 아래 본문 → 혜택 소개 순서
        assertThat(mail.html()).containsSubsequence("보호자님, 반갑습니다 😊", "아이에게 책도 읽어 주고 함께 놀고 싶지만,",
                "Q-Story는 이 고민에서 시작했어요.", "cid:welcome-greeting", "아이는 큐돌이와 그림책을 읽고,",
                "함께 나눌 이야기가 생겨요.</p>", "우리 아이 서재,<br>이렇게 이용해 보세요.");
        assertThat(mail.imageIds()).contains("greeting");
        // 피그마 02 인사말(2854:1248). 문단 일부 굵게는 본문과 같은 회색 굵은 글씨, 줄마다 굵게로 감싼 문단은 보라색 큰 글씨이고
        // 그림 아래 맺는 보라 문단은 한 단계 더 크다. 하트 이모지는 시안에서 지웠다.
        assertThat(mail.html()).contains("<strong style=\"color:#5a5062;font-weight:800\">부모님도 가끔은 쉬어 가고 싶은 날이 있잖아요.</strong>")
                .containsPattern("font-size:20px[^>]*color:#6340c0[^>]*>부모님이 잠시 여유를 갖는 동안에도<br>아이가 즐겁게")
                .containsPattern("font-size:22.5px[^>]*color:#6340c0[^>]*>함께 읽어 주지 못한 날에도,<br>함께 나눌 이야기가 생겨요.</p>")
                .doesNotContain("💜");
        assertThat(mail.text()).contains("아이는 큐돌이와 그림책을 읽고,").doesNotContain("**");
    }

    @Test
    void greetingImageCanBeHiddenOrReplaced() {
        var hidden = WelcomeMailRenderer.render(WelcomeContent.fill(Map.of("greetingImage", "none")), null, "a");
        assertThat(hidden.html()).doesNotContain("cid:welcome-greeting");
        var c = WelcomeContent.fill(Map.of("greetingImage", "aaaa1111"));
        c.validate();
        assertThat(c.chosenImageKeys()).containsExactly("aaaa1111");
        assertThat(WelcomeMailRenderer.render(c, null, "a").html()).contains("cid:photo-aaaa1111").doesNotContain("cid:welcome-greeting");
        assertThatThrownBy(WelcomeContent.fill(Map.of("greetingImage", "https://x.kr/a.png"))::validate).hasMessageContaining("인사 그림");
    }

    /** 피그마 MAIL-01 섹션 순서. 01 머리 → 02 인사 → 03 서재(노랑) → 04 이벤트(하늘, 광고판만) → 05 맺음말 → 06 꼬리말. */
    @Test
    void sectionsFollowFigmaOrder() {
        assertThat(render(Edition.PRESALE).html()).containsSubsequence("cid:welcome-hero", "cid:welcome-greeting", "cid:welcome-wave-yellow",
                "bgcolor=\"#ffe37a\"", "cid:welcome-openbook", "cid:welcome-library-books", "cid:welcome-report-chat", "cid:welcome-mom",
                "cid:welcome-thumb-robot", "cid:welcome-thumb-reporter", "cid:welcome-thumb-author", "cid:welcome-playroom",
                "cid:welcome-wave-sky", "bgcolor=\"#bfe4ff\"", "cid:welcome-winter-photo", "cid:welcome-week-top",
                "cid:welcome-ticket-notch", "cid:welcome-wave-night", "보호자님의 이야기도",
                "bgcolor=\"#7550d3\"", "cid:welcome-footer-logo", "광고 메일 수신 거부 / Unsubscribe");
        assertThat(render(Edition.BASIC).html()).containsSubsequence("cid:welcome-playroom", "cid:welcome-wave-white",
                "보호자님의 이야기도", "cid:welcome-footer-logo", "Q-Story 회원께 보내드리는 서비스 안내 메일이에요.");
    }

    @Test
    void reportTipLastParagraphBecomesTheParentBubble() {
        var mail = render(Edition.BASIC);
        assertThat(mail.html()).containsSubsequence("cid:welcome-report-chat", "이렇게 물어보세요.", "cid:welcome-mom",
                "border-radius:24px 24px 24px 4px", "“왜 멋진 종이 배를 타고");
        var single = WelcomeMailRenderer.render(WelcomeContent.fill(Map.of("reportTip", "한 문단뿐인 예시")), null, "a");
        assertThat(single.html()).contains("한 문단뿐인 예시").doesNotContain("cid:welcome-mom");
        var none = WelcomeMailRenderer.render(WelcomeContent.fill(Map.of("reportTip", "", "reportImage", "none")), null, "a");
        assertThat(none.imageIds()).doesNotContain("mom", "report-chat");
    }

    @Test
    void sectionTitlesKeepTheirLineBreaksInHtmlButNotInText() {
        var mail = render(Edition.BASIC);
        assertThat(mail.html()).contains("두 편의 동화를<br>자유롭게 읽어요.").contains("보호자님의 이야기도<br>들려주세요.")
                .contains("아이들이 책 속에서 더 많은 질문과 상상을<br>만날 수 있기를 바라며,");
        assertThat(mail.text()).contains("■ 두 편의 동화를 자유롭게 읽어요.").contains("보호자님의 이야기도 들려주세요.");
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
        // 로고는 머리 그림 안에 있어서 로고 아래 칸은 머리 그림 바로 아래다.
        assertThat(basic.html()).containsSubsequence("cid:welcome-hero", "로고 아래 글", "혜택 제목 아래 글", c.libraryTitle().substring(0, 4),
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
                "data-qs-gap=\"intro:0\"", "data-qs-gap=\"introAfter:0\"", "data-qs-gap=\"blockAfterGreeting:0\"", "data-qs-gap=\"blockAfterBenefitsTitle:0\"",
                "data-qs-gap=\"libraryBody:0\"", "data-qs-gap=\"reportBody:0\"", "data-qs-gap=\"worksBody:0\"",
                "data-qs-gap=\"blockBeforeClosing:0\"", "data-qs-gap=\"closingBody:0\"", "data-qs-gap=\"blockBeforeSignature:0\"",
                "data-qs-gap=\"blockAfterClosing:0\"").doesNotContain("blockAfterEvent");
        assertThat(WelcomeMailRenderer.render(WelcomeContent.DEFAULTS, MailEventFixtures.presale(), "지우", true).html())
                .contains("data-qs-gap=\"blockAfterEvent:0\"");
        for (Edition e : Edition.values()) assertThat(render(e).html()).doesNotContain("data-qs");
    }
}
