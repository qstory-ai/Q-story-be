package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.qstory.backend.common.error.ApiException;
import org.junit.jupiter.api.Test;

class MailHtmlPhotoTest {

    @Test
    void photoSplitsParagraphAndKeepsTextAroundIt() {
        String html = MailHtml.paras("앞 글\n[사진:abcd2345]\n뒤 글", "가");
        assertThat(html).containsSubsequence("앞 글</p>", "cid:photo-abcd2345", "<p", "뒤 글</p>");
        assertThat(MailHtml.photoKeys(html)).containsExactly("abcd2345");
    }

    @Test
    void photoWithLinkIsClickable() {
        String html = MailHtml.paras("[사진:abcd2345 https://qstory.ai.kr/winter]", "가");
        assertThat(html).contains("<a href=\"https://qstory.ai.kr/winter\" target=\"_blank\"").contains("cid:photo-abcd2345");
    }

    @Test
    void oneLineFieldsAndPlainTextDropPhotos() {
        assertThat(MailHtml.inline("제목 [사진:abcd2345]", "가")).isEqualTo("제목");
        assertThat(MailHtml.plain("위\n\n[사진:abcd2345]\n\n아래", "가")).isEqualTo("위\n\n아래");
    }

    @Test
    void scriptInLinkIsNotPossible() {
        // 주소에 따옴표나 꺾쇠가 들어가면 사진 표시로 보지 않고 모양 검사에서 막는다.
        assertThatThrownBy(() -> MailHtml.requirePhotoMarks("본문", "[사진:abcd2345 https://x.kr/\"onerror=]"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> MailHtml.requirePhotoMarks("본문", "[사진:ABCD2345]")).isInstanceOf(ApiException.class);
        MailHtml.requirePhotoMarks("본문", "[사진:abcd2345] 그리고 [사진:zz99zz99 https://a.kr/b?c=1]");
    }

    @Test
    void campaignBodyGetsPhotosAndTextVersionDropsThem() {
        var mail = AdminMailRenderer.render(MailAudience.ALL, "제목", "안녕하세요\n\n[사진:abcd2345]\n\n끝", "가", false);
        assertThat(mail.html()).contains("cid:photo-abcd2345");
        assertThat(mail.text()).startsWith("안녕하세요\n\n끝").doesNotContain("사진");
    }

    @Test
    void alignAndWidthOptionsInAnyOrder() {
        String html = MailHtml.paras("[사진:abcd2345 50% https://qstory.ai.kr 왼쪽]", "가");
        assertThat(html).contains("align=\"left\"").contains("text-align:left").contains("width:50%;")
                .contains("<a href=\"https://qstory.ai.kr\"");
        assertThat(MailHtml.paras("[사진:abcd2345]", "가")).contains("align=\"center\"").contains("width:auto;");
        assertThat(MailHtml.paras("[사진:abcd2345 오른쪽 100%]", "가")).contains("text-align:right").contains("width:100%;");
        MailHtml.requirePhotoMarks("본문", "[사진:abcd2345 가운데 10%] [사진:zz99zz99 오른쪽]");
    }

    @Test
    void unknownOrRepeatedOptionsAreRejected() {
        for (String bad : new String[] {"[사진:abcd2345 위쪽]", "[사진:abcd2345 왼쪽 오른쪽]", "[사진:abcd2345 5%]",
                "[사진:abcd2345 120%]", "[사진:abcd2345 50% 30%]", "[사진:abcd2345 http://a.kr]"}) {
            assertThatThrownBy(() -> MailHtml.requirePhotoMarks("본문", bad)).as(bad).isInstanceOf(ApiException.class);
        }
    }
}
