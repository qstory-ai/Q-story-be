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
        // 소개 글 아래 보라 버튼, 티켓 안 흰 버튼, 그 아래 옅은 작은 글 순서다.
        assertThat(html).containsSubsequence("1월 한 달", "background:#7550d3\"><a href=\"https://q.test/winter?from=email\"",
                "일반 19,900원", "background:#ffffff\"><a href=\"https://q.test/winter?from=email\"", "color:#d5c5f5", "지금은 결제하지 않아요.")
                .doesNotContain("---");
        String text = EventBlockRenderer.text(BLOCK, PHASE, "");
        assertThat(text).containsSubsequence("일반 19,900원", "사전 신청하러 가기 →: https://q.test/winter?from=email", "지금은 결제하지 않아요.")
                .doesNotContain("---");
    }

    @Test
    void noticeWithoutDashesIsUnchanged() {
        assertThat(EventBlockRenderer.splitNotice("제목\n\n본문")).containsExactly("제목\n\n본문", "");
        assertThat(EventBlockRenderer.splitNotice(null)).containsExactly("", "");
    }
}
