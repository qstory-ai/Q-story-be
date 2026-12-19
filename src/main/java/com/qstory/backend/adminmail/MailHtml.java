package com.qstory.backend.adminmail;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 디자인된 메일(가입 안내, 이벤트 블록)이 같이 쓰는 HTML 조각과 글 다듬기.
 *
 * <p>운영자 문구는 모두 이스케이프한 뒤 문단·줄바꿈·**굵게**·https 링크만 살린다. 표 레이아웃과 인라인 스타일만 쓴다.
 * {이름}은 받는 사람 이름으로 바꾼다.
 */
final class MailHtml {

    static final String FONT = "'Pretendard','Apple SD Gothic Neo','Malgun Gothic','맑은 고딕',sans-serif";
    static final String PURPLE = "#6a4ee0";
    static final String INK = "#1f1d2b";
    static final String TEXT = "#4a4858";
    static final String MUTED = "#8a8798";
    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*");
    private static final Pattern URL = Pattern.compile("https://[^\\s<>\"']+");

    private MailHtml() {}

    static String img(String id, String alt, int width, int height) {
        return "<img src=\"cid:welcome-" + id + "\" alt=\"" + esc(alt) + "\" width=\"" + width + "\""
                + " style=\"display:block;width:100%;max-width:" + width + "px;height:auto;border:0;outline:none;text-decoration:none;margin:0 auto\">";
    }

    static String button(String label, String url, String who) {
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>"
                + "<td align=\"center\" bgcolor=\"" + PURPLE + "\" style=\"border-radius:12px;background:" + PURPLE + "\">"
                + "<a href=\"" + esc(url.trim()) + "\" target=\"_blank\" style=\"display:block;padding:16px 20px;font-size:17px;"
                + "font-weight:800;color:#ffffff;text-decoration:none;border-radius:12px;font-family:" + FONT + "\">"
                + inline(label, who) + "</a></td></tr></table>";
    }

    static String paras(String text, String who) {
        return paras(text, who, PURPLE);
    }

    static String paras(String text, String who, String strong) {
        StringBuilder out = new StringBuilder();
        for (String block : normalize(text, who).split("\n{2,}")) {
            if (block.isBlank()) continue;
            out.append("<p style=\"margin:0 0 12px;font-size:15px;line-height:1.75;color:").append(TEXT).append("\">")
                    .append(format(block, strong)).append("</p>");
        }
        return out.toString();
    }

    static String lines(String text, String who) {
        return format(normalize(text, who), PURPLE);
    }

    static String inline(String text, String who) {
        return inline(text, who, PURPLE);
    }

    static String inline(String text, String who, String strong) {
        return format(normalize(text, who).replace("\n", " "), strong);
    }

    /** 이스케이프 → **굵게** → https 링크 → 줄바꿈. 이스케이프를 먼저 해서 운영자 글이 태그로 해석되지 않는다. */
    static String format(String raw, String strong) {
        String s = esc(raw);
        Matcher b = BOLD.matcher(s);
        StringBuilder out = new StringBuilder();
        while (b.find()) {
            b.appendReplacement(out, Matcher.quoteReplacement(
                    "<strong style=\"color:" + strong + ";font-weight:800\">" + b.group(1) + "</strong>"));
        }
        b.appendTail(out);
        Matcher u = URL.matcher(out.toString());
        StringBuilder linked = new StringBuilder();
        while (u.find()) {
            u.appendReplacement(linked, Matcher.quoteReplacement(
                    "<a href=\"" + u.group() + "\" style=\"color:" + PURPLE + "\">" + u.group() + "</a>"));
        }
        u.appendTail(linked);
        return linked.toString().replace("\n", "<br>");
    }

    static String normalize(String text, String who) {
        return text.replace("\r\n", "\n").replace(AdminMailRenderer.NAME_TOKEN, who).strip();
    }

    static String plain(String text, String who) {
        return normalize(text, who).replace("**", "");
    }

    static String esc(String s) {
        return AdminMailRenderer.escape(s);
    }
}
