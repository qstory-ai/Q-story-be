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

    @Test
    void photosOnOneLineMakeARowAndOthersStack() {
        var units = MailHtml.units("앞\n[사진:aaaa1111] [사진:bbbb2222]\n[사진:cccc3333]");
        assertThat(units).hasSize(3);
        assertThat(units.get(0)).isEqualTo(new MailHtml.Text("앞"));
        assertThat(((MailHtml.Photos) units.get(1)).marks()).extracting(MailHtml.PhotoMark::key).containsExactly("aaaa1111", "bbbb2222");
        assertThat(((MailHtml.Photos) units.get(2)).marks()).extracting(MailHtml.PhotoMark::key).containsExactly("cccc3333");

        String html = MailHtml.paras("[사진:aaaa1111] [사진:bbbb2222 https://a.kr]", "가");
        assertThat(html).contains("max-width:268px").contains("<!--[if mso]>").contains("<a href=\"https://a.kr\"")
                .doesNotContain("display:flex");
        assertThat(html.split("max-width:268px", -1)).hasSize(3);
    }

    @Test
    void manyPhotosOnOneLineWrapAfterFour() {
        String html = MailHtml.paras("[사진:aaaa1111] [사진:bbbb2222] [사진:cccc3333] [사진:dddd4444] [사진:eeee5555]", "가");
        assertThat(html.split("max-width:134px", -1)).hasSize(5);
        assertThat(html).contains("cid:photo-eeee5555");
    }

    @Test
    void sidePhotoSitsNextToTheTextRightAfterIt() {
        var units = MailHtml.units("[사진:aaaa1111 글옆 오른쪽]\n옆 글\n\n다음 문단");
        assertThat(units.get(0)).isInstanceOf(MailHtml.Side.class);
        assertThat(((MailHtml.Side) units.get(0)).text()).isEqualTo("옆 글");
        assertThat(units.get(1)).isEqualTo(new MailHtml.Text("다음 문단"));

        String right = MailHtml.paras("[사진:aaaa1111 글옆 오른쪽]\n옆 글", "가");
        assertThat(right).contains("dir=\"rtl\"").contains("max-width:214px").contains("max-width:322px")
                .containsSubsequence("cid:photo-aaaa1111", "옆 글</p>");
        String left = MailHtml.paras("[사진:aaaa1111 글옆 50%]\n옆 글", "가");
        assertThat(left).contains("dir=\"ltr\"").contains("max-width:268px").doesNotContain("dir=\"rtl\"");
        // 뒤에 글이 없으면 보통 사진처럼 그린다.
        assertThat(MailHtml.units("앞 글\n[사진:aaaa1111 글옆]").get(1)).isInstanceOf(MailHtml.Photos.class);
        MailHtml.requirePhotoMarks("본문", "[사진:aaaa1111 글옆 왼쪽 30%]");
        assertThatThrownBy(() -> MailHtml.requirePhotoMarks("본문", "[사진:aaaa1111 글옆 글옆]")).isInstanceOf(ApiException.class);
    }

    @Test
    void previewMarksNumberGapsAndPhotosInOrder() {
        String html = MailHtml.paras("가\n\n[사진:aaaa1111] [사진:bbbb2222]\n\n[사진:cccc3333 글옆]\n나", "x", MailHtml.PURPLE, 536, "intro");
        assertThat(html).containsSubsequence("data-qs-gap=\"intro:0\"", "가</p>", "data-qs-gap=\"intro:1\"",
                "data-qs-photo=\"intro:0\"", "data-qs-photo=\"intro:1\"", "data-qs-gap=\"intro:2\"",
                "data-qs-photo=\"intro:2\"", "나</p>", "data-qs-gap=\"intro:3\"");
        assertThat(MailHtml.paras("", "x", MailHtml.PURPLE, 536, "blockTop")).isEqualTo("<div data-qs-gap=\"blockTop:0\"></div>");
        assertThat(MailHtml.paras("가\n\n[사진:aaaa1111]", "x")).doesNotContain("data-qs");
    }

    @Test
    void campaignBodyUsesTheSameLayout() {
        var mail = AdminMailRenderer.render(MailAudience.ALL, "제목", "[사진:aaaa1111] [사진:bbbb2222]\n\n[사진:cccc3333 글옆]\n옆 글", "가", false);
        assertThat(mail.html()).contains("max-width:260px").contains("max-width:208px").contains("옆 글</p>");
        assertThat(mail.text()).contains("옆 글").doesNotContain("사진");
    }
}
