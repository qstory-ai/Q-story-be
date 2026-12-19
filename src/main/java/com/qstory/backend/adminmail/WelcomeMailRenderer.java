package com.qstory.backend.adminmail;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 디자인된 가입 안내 메일 한 통(제목, 글자 본문, HTML 본문)을 만든다. 입력만으로 결과가 정해진다.
 *
 * <p>HTML은 메일 앱(Gmail, 네이버, 아웃룩, iOS 메일)에서 깨지지 않게 표 레이아웃과 인라인 스타일만 쓴다. 폭은 600px이고
 * 좁은 화면에서는 이미지가 줄어든다. 이미지는 cid:welcome-*로 가리키고, 보낼 때 WelcomeMailImages의 파일을 함께 붙인다.
 * 운영자 문구는 모두 이스케이프한 뒤 문단·줄바꿈·**굵게**·https 링크만 살린다.
 *
 * <p>판(WelcomeVariant)마다 다른 곳은 Winter 안내 상자와 꼬리말뿐이다.
 * (1) BEFORE_PRESALE, (2) PRESALE_OPEN은 광고 메일이라 제목 앞에 (광고)를 붙이고 Winter 안내 상자, 사업자 정보, 수신 거부 안내를 넣는다.
 * (1)은 상자 끝에 사전 신청 시작 안내만, (2)는 사전 신청 기한 안내와 프로그램 보기 버튼을 넣는다.
 * (3) BASIC은 광고 문구가 없는 서비스 안내 메일이다. Winter 상자, (광고), 사업자 정보, 수신 거부 안내를 모두 뺀다.
 */
public final class WelcomeMailRenderer {

    static final String AD_PREFIX = "(광고) ";
    private static final String FONT = "'Pretendard','Apple SD Gothic Neo','Malgun Gothic','맑은 고딕',sans-serif";
    private static final String PURPLE = "#6a4ee0";
    private static final String INK = "#1f1d2b";
    private static final String TEXT = "#4a4858";
    private static final String MUTED = "#8a8798";
    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*");
    private static final Pattern URL = Pattern.compile("https://[^\\s<>\"']+");

    public record Rendered(String subject, String text, String html, List<String> imageIds) {
        AdminMailRenderer.Rendered plain() {
            return new AdminMailRenderer.Rendered(subject, text, html);
        }
    }

    private WelcomeMailRenderer() {}

    public static Rendered render(WelcomeContent c, WelcomeVariant variant, String name) {
        String who = name == null || name.isBlank() ? "회원" : name.trim();
        boolean marketing = variant.advertising();
        String subject = c.subject().trim().replace(AdminMailRenderer.NAME_TOKEN, who);
        if (marketing && !subject.startsWith("(광고)")) subject = AD_PREFIX + subject;
        List<String> images = new ArrayList<>(List.of("logo", "hero", "icon-books", "icon-talk", "report", "icon-palette",
                "thumb-robot", "thumb-reporter", "thumb-author"));
        if (marketing) images.add("snow");

        StringBuilder h = new StringBuilder(24_000);
        h.append("<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<meta name=\"color-scheme\" content=\"light\"><title>").append(esc(subject)).append("</title></head>")
                .append("<body style=\"margin:0;padding:0;background:#f3f1fa;-webkit-text-size-adjust:100%\">")
                .append("<div style=\"display:none;max-height:0;overflow:hidden;opacity:0\">")
                .append(esc(firstSentence(c.intro(), who))).append("</div>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#f3f1fa\">")
                .append("<tr><td align=\"center\" style=\"padding:24px 12px\">")
                .append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#ffffff\"")
                .append(" style=\"width:100%;max-width:600px;background:#ffffff;border-radius:16px;font-family:").append(FONT).append("\">");

        // 로고, 배너
        row(h, "padding:28px 24px 18px", "align=\"center\"",
                img("logo", "Q-Story", 115, 46));
        row(h, "padding:0 16px", "", img("hero", "Q-Story에 오신 걸 환영해요!", 568, 207));

        // 인사
        row(h, "padding:32px 32px 0", "",
                heading(c.greetingTitle(), who, 18) + paras(c.intro(), who));
        divider(h);

        // 혜택 소개
        row(h, "padding:0 32px", "", "<div style=\"margin:0 0 20px;font-size:21px;line-height:1.4;font-weight:800;color:" + INK
                + ";letter-spacing:-0.3px\">" + inline(c.benefitsTitle(), who) + "</div>");

        // 1. 동화
        row(h, "padding:0 32px", "", iconTitle("icon-books", c.libraryTitle(), who) + paras(c.libraryBody(), who));
        row(h, "padding:6px 32px 8px", "", button(c.buttonLabel(), c.buttonUrl(), who));

        // 2. 리포트
        StringBuilder report = new StringBuilder()
                .append(iconTitle("icon-talk", c.reportTitle(), who)).append(paras(c.reportBody(), who))
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"")
                .append(" style=\"border:1px solid #e6e3ef;border-radius:14px;margin:4px 0 0\"><tr><td style=\"padding:14px 14px 4px\">")
                .append(img("report", "아이의 독서 여정 리포트 화면 예시", 506, 110))
                .append("</td></tr>");
        if (!c.reportTip().isBlank()) {
            report.append("<tr><td style=\"padding:6px 20px 18px;font-size:15px;line-height:1.7;color:").append(INK).append("\">")
                    .append(lines(c.reportTip(), who)).append("</td></tr>");
        }
        report.append("</table>").append(caption(c.reportCaption(), who));
        row(h, "padding:28px 32px 0", "", report.toString());

        // 3. 작품
        StringBuilder works = new StringBuilder()
                .append(iconTitle("icon-palette", c.worksTitle(), who)).append(paras(c.worksBody(), who))
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>")
                .append(work("thumb-robot", c.workLabel1(), who, "padding-right:6px"))
                .append(work("thumb-reporter", c.workLabel2(), who, "padding:0 3px"))
                .append(work("thumb-author", c.workLabel3(), who, "padding-left:6px"))
                .append("</tr></table>").append(caption(c.worksCaption(), who));
        row(h, "padding:28px 32px 0", "", works.toString());

        // Winter 1기 안내(광고판만). winterEnabled가 꺼져 있어도 광고판을 고르면 그대로 그린다.
        // 실제 가입 메일은 꺼져 있으면 WelcomeVariant.pick이 BASIC을 고르므로 이 상자가 나가지 않는다.
        if (marketing) {
            String notice = variant == WelcomeVariant.BEFORE_PRESALE ? c.winterBeforeOpen() : c.winterAfterOpen();
            StringBuilder box = new StringBuilder()
                    .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#eef3fd\"")
                    .append(" style=\"background:#eef3fd;border-radius:16px\"><tr>")
                    .append("<td style=\"padding:26px 26px 14px\">")
                    // 눈송이는 제목 줄 오른쪽에만 둔다. 본문까지 옆 칸을 차지하면 좁은 화면에서 글줄이 너무 짧아진다.
                    .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr><td valign=\"top\">")
                    .append("<div style=\"font-size:14px;font-weight:700;color:#4669d1;margin:0 0 6px\">").append(inline(c.winterEyebrow(), who)).append("</div>")
                    .append("<div style=\"font-size:22px;line-height:1.45;font-weight:800;color:#2a4cb4;margin:0 0 14px\">")
                    .append(lines(c.winterTitle(), who)).append("</div>")
                    .append("</td><td width=\"44\" valign=\"top\" align=\"right\">").append(img("snow", "", 36, 37)).append("</td></tr></table>")
                    .append(paras(c.winterBody(), who, "#2a4cb4"))
                    .append("<div style=\"border-top:1px solid #d5e0f8;margin:6px 0 16px;font-size:0;line-height:0\">&nbsp;</div>")
                    .append(paras(notice, who, "#2a4cb4"));
            if (variant == WelcomeVariant.PRESALE_OPEN) {
                box.append("<div style=\"padding:4px 0 12px\">").append(button(c.winterButtonLabel(), c.winterButtonUrl(), who)).append("</div>");
            }
            box.append("</td></tr></table>");
            row(h, "padding:32px 32px 0", "", box.toString());
        }

        // 마무리, 서명
        divider(h);
        StringBuilder closing = new StringBuilder()
                .append(heading(c.closingTitle(), who, 20)).append(paras(c.closingBody(), who));
        if (!c.signOff().isBlank()) {
            closing.append("<p style=\"margin:18px 0 4px;font-size:15px;line-height:1.7;color:").append(INK).append("\">")
                    .append(lines(c.signOff(), who)).append("</p>");
        }
        closing.append("<p style=\"margin:0;font-size:17px;font-weight:800;color:").append(PURPLE).append("\">")
                .append(inline(c.signature(), who)).append("</p>");
        row(h, "padding:0 32px 36px", "", closing.toString());

        // 꼬리말
        StringBuilder foot = new StringBuilder()
                .append("<div style=\"margin:0 0 6px\">Q-Story · 회원가입 안내 메일</div>")
                .append("<div style=\"margin:0 0 6px\">")
                .append(marketing ? "광고성 이메일 수신에 동의한 회원에게 보내드려요." : "Q-Story 회원께 보내드리는 서비스 안내 메일이에요.")
                .append("</div>");
        if (marketing) {
            foot.append("<div style=\"margin:0 0 10px\">").append(lines(c.businessInfo(), who)).append("</div>")
                    .append("<div><a href=\"").append(esc(c.unsubscribeUrl().trim()))
                    .append("\" style=\"color:").append(PURPLE).append(";font-weight:700;text-decoration:underline\">광고 메일 수신 거부</a></div>")
                    .append("<div style=\"margin:6px 0 0\">로그인 후 마이페이지 &gt; 알림 설정에서 마케팅 알림을 꺼 주세요.</div>");
        }
        h.append("<tr><td align=\"center\" bgcolor=\"#f6f4fb\" style=\"padding:24px 24px 28px;background:#f6f4fb;")
                .append("border-radius:0 0 16px 16px;font-size:12px;line-height:1.6;color:").append(MUTED).append("\">")
                .append(foot).append("</td></tr>");

        h.append("</table></td></tr></table></body></html>");
        return new Rendered(subject, text(c, variant, who), h.toString(), List.copyOf(images));
    }

    /** HTML을 못 보는 메일 앱용 글자 본문. */
    private static String text(WelcomeContent c, WelcomeVariant variant, String who) {
        boolean marketing = variant.advertising();
        StringBuilder t = new StringBuilder();
        t.append(plain(c.greetingTitle(), who)).append("\n\n").append(plain(c.intro(), who)).append("\n\n")
                .append(plain(c.benefitsTitle(), who)).append("\n\n")
                .append("■ ").append(plain(c.libraryTitle(), who)).append("\n").append(plain(c.libraryBody(), who)).append("\n")
                .append(plain(c.buttonLabel(), who)).append(": ").append(c.buttonUrl().trim()).append("\n\n")
                .append("■ ").append(plain(c.reportTitle(), who)).append("\n").append(plain(c.reportBody(), who)).append("\n\n")
                .append("■ ").append(plain(c.worksTitle(), who)).append("\n").append(plain(c.worksBody(), who)).append("\n\n");
        if (marketing) {
            t.append("■ ").append(plain(c.winterEyebrow(), who)).append("\n").append(plain(c.winterTitle(), who)).append("\n\n")
                    .append(plain(c.winterBody(), who)).append("\n\n");
            if (variant == WelcomeVariant.BEFORE_PRESALE) {
                t.append(plain(c.winterBeforeOpen(), who)).append("\n\n");
            } else {
                t.append(plain(c.winterAfterOpen(), who)).append("\n")
                        .append(plain(c.winterButtonLabel(), who)).append(": ").append(c.winterButtonUrl().trim()).append("\n\n");
            }
        }
        t.append(plain(c.closingTitle(), who)).append("\n").append(plain(c.closingBody(), who)).append("\n\n");
        if (!c.signOff().isBlank()) t.append(plain(c.signOff(), who)).append("\n");
        t.append(plain(c.signature(), who)).append("\n\n----\n")
                .append(marketing ? "광고성 이메일 수신에 동의한 회원에게 보내드려요.\n" + plain(c.businessInfo(), who)
                        + "\n수신 거부: " + c.unsubscribeUrl().trim() + " (로그인 후 마이페이지 > 알림 설정에서 마케팅 알림 끄기)"
                        : "Q-Story 회원께 보내드리는 서비스 안내 메일이에요.")
                .append("\n");
        return t.toString();
    }

    private static void row(StringBuilder h, String padding, String attrs, String inner) {
        h.append("<tr><td ").append(attrs).append(" style=\"").append(padding).append("\">").append(inner).append("</td></tr>");
    }

    private static void divider(StringBuilder h) {
        h.append("<tr><td style=\"padding:28px 32px\"><div style=\"border-top:1px solid #ebe8f2;font-size:0;line-height:0\">&nbsp;</div></td></tr>");
    }

    private static String img(String id, String alt, int width, int height) {
        return "<img src=\"cid:welcome-" + id + "\" alt=\"" + esc(alt) + "\" width=\"" + width + "\""
                + " style=\"display:block;width:100%;max-width:" + width + "px;height:auto;border:0;outline:none;text-decoration:none;margin:0 auto\">";
    }

    private static String heading(String text, String who, int size) {
        return "<div style=\"margin:0 0 14px;font-size:" + size + "px;line-height:1.4;font-weight:800;color:" + INK
                + ";letter-spacing:-0.3px\">" + inline(text, who) + "</div>";
    }

    private static String iconTitle(String icon, String title, String who) {
        return "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 0 10px\"><tr>"
                + "<td width=\"38\" valign=\"middle\" style=\"padding-right:10px\">"
                + "<img src=\"cid:welcome-" + icon + "\" alt=\"\" width=\"38\" height=\"38\" style=\"display:block;border:0\"></td>"
                + "<td valign=\"middle\" style=\"font-size:18px;line-height:1.4;font-weight:800;color:" + INK + ";letter-spacing:-0.3px\">"
                + inline(title, who) + "</td></tr></table>";
    }

    private static String button(String label, String url, String who) {
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>"
                + "<td align=\"center\" bgcolor=\"" + PURPLE + "\" style=\"border-radius:12px;background:" + PURPLE + "\">"
                + "<a href=\"" + esc(url.trim()) + "\" target=\"_blank\" style=\"display:block;padding:16px 20px;font-size:17px;"
                + "font-weight:800;color:#ffffff;text-decoration:none;border-radius:12px;font-family:" + FONT + "\">"
                + inline(label, who) + "</a></td></tr></table>";
    }

    private static String work(String id, String label, String who, String padding) {
        return "<td width=\"33%\" valign=\"top\" align=\"center\" style=\"" + padding + "\">"
                + "<img src=\"cid:welcome-" + id + "\" alt=\"" + esc(plain(label, who)) + "\" width=\"172\""
                + " style=\"display:block;width:100%;max-width:172px;height:auto;border:0;border-radius:10px\">"
                + "<div style=\"padding:8px 0 0;font-size:14px;font-weight:700;color:" + INK + "\">" + inline(label, who) + "</div></td>";
    }

    private static String caption(String text, String who) {
        if (text.isBlank()) return "";
        return "<div style=\"padding:10px 0 0;text-align:center;font-size:13px;color:" + MUTED + "\">" + inline(text, who) + "</div>";
    }

    private static String paras(String text, String who) {
        return paras(text, who, PURPLE);
    }

    private static String paras(String text, String who, String strong) {
        StringBuilder out = new StringBuilder();
        for (String block : normalize(text, who).split("\n{2,}")) {
            if (block.isBlank()) continue;
            out.append("<p style=\"margin:0 0 12px;font-size:15px;line-height:1.75;color:").append(TEXT).append("\">")
                    .append(format(block, strong)).append("</p>");
        }
        return out.toString();
    }

    private static String lines(String text, String who) {
        return format(normalize(text, who), PURPLE);
    }

    private static String inline(String text, String who) {
        return format(normalize(text, who).replace("\n", " "), PURPLE);
    }

    /** 이스케이프 → **굵게** → https 링크 → 줄바꿈. 이스케이프를 먼저 해서 운영자 글이 태그로 해석되지 않는다. */
    private static String format(String raw, String strong) {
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

    private static String normalize(String text, String who) {
        return text.replace("\r\n", "\n").replace(AdminMailRenderer.NAME_TOKEN, who).strip();
    }

    private static String plain(String text, String who) {
        return normalize(text, who).replace("**", "");
    }

    private static String firstSentence(String intro, String who) {
        String p = plain(intro, who).split("\n")[0];
        return p.length() > 90 ? p.substring(0, 90) : p;
    }

    private static String esc(String s) {
        return AdminMailRenderer.escape(s);
    }
}
