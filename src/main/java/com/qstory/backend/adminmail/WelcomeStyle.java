package com.qstory.backend.adminmail;

import java.util.regex.Pattern;

/**
 * 가입 안내 메일(피그마 MAIL-01, 2854:1217)의 색과 글자 크기, 자주 쓰는 조각. WelcomeMailRenderer와 EventBlockRenderer가 같이 쓴다.
 *
 * <p>메일 폭은 시안과 같은 640px이고 글자 크기도 시안 그대로다. 제목 32, 카드 제목 26, 본문 18, 강조와 버튼 20.
 * 글꼴은 나눔스퀘어라운드가 먼저고, 없는 기기(대부분)는 Pretendard와 시스템 고딕으로 나온다.
 */
final class WelcomeStyle {

    static final String FONT = "'NanumSquareRound','나눔스퀘어라운드'," + MailHtml.FONT;

    static final String INK = "#27222d";
    static final String TEXT = "#5a5062";
    static final String BRAND = "#6340c0";
    static final String ACTION = "#7550d3";
    static final String YELLOW = "#ffe37a";
    static final String HIGHLIGHT = "#ffdb5c";
    static final String SKY = "#bfe4ff";
    static final String SKY_LINE = "#97d2fd";
    static final String SKY_DEEP = "#236089";
    static final String LINE = "#e8e2ee";
    static final String LETTER = "#f5f1fd";

    /** 카드 섹션 좌우 여백 40px를 뺀 카드 폭, 카드 안 여백 32px를 뺀 안쪽 폭. */
    static final int CARD = 560;
    static final int CARD_INNER = 496;

    static final String BODY = "font-size:18px;line-height:28px;color:" + TEXT;

    /** 한 줄 전체가 **...**인지. 가운데에 다른 **가 끼면 아니다. */
    private static final Pattern WHOLE_BOLD = Pattern.compile("\\*\\*(?:(?!\\*\\*).)+\\*\\*");

    private WelcomeStyle() {}

    /** 줄바꿈을 살린 짧은 글(제목 등). 사진 표시는 지운다. */
    static String multi(String text, String who, String strong) {
        return MailHtml.format(MailHtml.withoutPhotos(MailHtml.normalize(text, who)), strong);
    }

    static boolean wholeBold(String text) {
        return !text.isBlank() && text.lines().allMatch(l -> WHOLE_BOLD.matcher(l.strip()).matches());
    }

    static String p(String text, String style, String strong) {
        return "<p style=\"margin:0 0 16px;" + style + "\">" + MailHtml.format(text, strong) + "</p>";
    }

    static String title(String text, String who, int size, int lineHeight, String align) {
        return "<div style=\"margin:0;font-size:" + size + "px;line-height:" + lineHeight + "px;font-weight:800;color:" + INK
                + ";letter-spacing:-0.4px;text-align:" + align + "\">" + multi(text, who, BRAND) + "</div>";
    }

    /** 알약 모양 버튼. 시안대로 높이 64px(글자 20/30에 위아래 17px)다. */
    static String pill(String label, String url, String who, String bg, String fg) {
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>"
                + "<td align=\"center\" bgcolor=\"" + bg + "\" style=\"border-radius:999px;background:" + bg + "\">"
                + "<a href=\"" + MailHtml.esc(url.trim()) + "\" target=\"_blank\" style=\"display:block;padding:17px 20px;font-size:20px;"
                + "line-height:30px;font-weight:700;color:" + fg + ";text-decoration:none;border-radius:999px;font-family:" + FONT + "\">"
                + MailHtml.inline(label, who, fg) + "</a></td></tr></table>";
    }

    /** 폭을 꽉 채우는 그림 한 줄. 글자 크기 0으로 그림 아래 틈을 없앤다. */
    static String bleed(String img) {
        return "<div style=\"font-size:0;line-height:0\">" + img + "</div>";
    }

    static String table(String attrs, String style, String inner) {
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"" + attrs
                + " style=\"" + style + "\">" + inner + "</table>";
    }
}
