package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class EventBlockTicketTest {

    private static final MailEvent.Block BLOCK = new MailEvent.Block("모험대 · 4~9세", "책 읽지?", "방학 동안\n\n1월 한 달",
            List.of(), "", "");
    private static final MailEvent.Phase PHASE = new MailEvent.Phase("사전 신청", null, null,
            "**할인**돼요.\n\n일반 19,900원\n---\n지금은 결제하지 않아요.", "사전 신청하러 가기 →", "https://q.test/winter");

    @Test
    void introGetsThePhaseButtonAndTextAfterDashesGoesUnderTheTicketButton() {
        String html = EventBlockRenderer.html(BLOCK, PHASE, "");
        // 소개 글 아래 보라 버튼, 노란 티켓 안 보라 버튼, 그 아래 작은 회색 글 순서다(MAIL-02 04).
        assertThat(html).containsSubsequence("1월 한 달", "background:#7550d3\"><a href=\"https://q.test/winter?from=email\"",
                "bgcolor=\"#ffe37a\"", "일반 19,900원", "background:#7550d3\"><a href=\"https://q.test/winter?from=email\"",
                "color:#5a5062", "지금은 결제하지 않아요.")
                .doesNotContain("---").doesNotContain("cid:welcome-price-arrow");
        String text = EventBlockRenderer.text(BLOCK, PHASE, "");
        assertThat(text).containsSubsequence("일반 19,900원", "사전 신청하러 가기 →: https://q.test/winter?from=email", "지금은 결제하지 않아요.")
                .doesNotContain("---");
    }

    @Test
    void badgePricesAndPeriodsFillTheTicketCard() {
        MailEvent.Phase p = new MailEvent.Phase("사전 신청", null, null, "**최대 10,000원 할인**돼요.\n\n놓쳐도 일반가로 살 수 있어요.",
                "사전 신청하러 가기 →", "https://q.test/winter", "3일까지 신청하면 할인!",
                List.of(new MailEvent.Price("기본형", "5,000원 할인", "24,900원", "19,900원"), new MailEvent.Price("프리미엄", "", "", "49,900원")),
                List.of(new MailEvent.Period("사전 신청 기간", "12월 28일~1월 3일")));
        String html = EventBlockRenderer.html(BLOCK, p, "");
        // 강조 한 줄은 소개 글 바로 아래 분홍 칸이다. 가격표와 기간은 티켓 제목 아래 흰 카드 안, 남은 안내는 카드 맨 아래다.
        assertThat(html).containsSubsequence("1월 한 달", "background:#ffe0e8", "3일까지 신청하면 할인!", "background:#7550d3",
                "최대 10,000원 할인", "기본형", "5,000원 할인", "text-decoration:line-through", "24,900원", "cid:welcome-price-arrow",
                "19,900원", "프리미엄", "49,900원", "사전 신청 기간", "12월 28일~1월 3일", "놓쳐도 일반가로 살 수 있어요.",
                "사전 신청하러 가기");
        // 일반가가 없는 줄에는 지운 가격과 화살표를 그리지 않는다.
        String premiumRow = html.substring(html.indexOf("프리미엄"), html.indexOf("49,900원"));
        assertThat(premiumRow).doesNotContain("line-through").doesNotContain("price-arrow");
        assertThat(EventBlockRenderer.imageIds(BLOCK, p)).contains("price-arrow", "ticket-notch");
        String text = EventBlockRenderer.text(BLOCK, p, "");
        assertThat(text).containsSubsequence("3일까지 신청하면 할인!", "최대 10,000원 할인돼요.", "- 기본형 (5,000원 할인): 24,900원 → 19,900원",
                "- 프리미엄: 49,900원", "- 사전 신청 기간: 12월 28일~1월 3일", "사전 신청하러 가기 →: https://q.test/winter?from=email");
    }

    @Test
    void phaseWithNothingToShowHasNoTicket() {
        MailEvent.Phase empty = new MailEvent.Phase("모집", null, null, "", "", "");
        assertThat(EventBlockRenderer.html(BLOCK, empty, "")).doesNotContain("cid:welcome-ticket-notch").doesNotContain("#ffe37a");
        assertThat(EventBlockRenderer.imageIds(BLOCK, empty)).doesNotContain("ticket-notch", "price-arrow");
    }

    @Test
    void noticeWithoutDashesIsUnchanged() {
        assertThat(EventBlockRenderer.splitNotice("제목\n\n본문")).containsExactly("제목\n\n본문", "");
        assertThat(EventBlockRenderer.splitNotice(null)).containsExactly("", "");
    }
}
