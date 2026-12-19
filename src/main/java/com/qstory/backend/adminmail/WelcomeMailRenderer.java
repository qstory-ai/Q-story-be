package com.qstory.backend.adminmail;

import static com.qstory.backend.adminmail.MailHtml.FONT;
import static com.qstory.backend.adminmail.MailHtml.INK;
import static com.qstory.backend.adminmail.MailHtml.MUTED;
import static com.qstory.backend.adminmail.MailHtml.PURPLE;
import static com.qstory.backend.adminmail.MailHtml.button;
import static com.qstory.backend.adminmail.MailHtml.esc;
import static com.qstory.backend.adminmail.MailHtml.img;
import static com.qstory.backend.adminmail.MailHtml.inline;
import static com.qstory.backend.adminmail.MailHtml.lines;
import static com.qstory.backend.adminmail.MailHtml.paras;
import static com.qstory.backend.adminmail.MailHtml.plain;

import java.util.ArrayList;
import java.util.List;

/**
 * 디자인된 가입 안내 메일 한 통(제목, 글자 본문, HTML 본문)을 만든다. 입력만으로 결과가 정해진다.
 *
 * <p>HTML은 메일 앱(Gmail, 네이버, 아웃룩, iOS 메일)에서 깨지지 않게 표 레이아웃과 인라인 스타일만 쓴다. 폭은 600px이고
 * 좁은 화면에서는 이미지가 줄어든다. 이미지는 cid:welcome-*로 가리키고, 보낼 때 WelcomeMailImages의 파일을 함께 붙인다.
 * 운영자 문구는 모두 이스케이프한 뒤 문단·줄바꿈·**굵게**·https 링크만 살린다(MailHtml).
 *
 * <p>이벤트(slot)를 주면 광고판이다. 제목 앞에 (광고)를 붙이고 작품 섹션 뒤에 이벤트 블록(EventBlockRenderer)을,
 * 꼬리말에 사업자 정보와 수신 거부 안내를 넣는다. slot이 null이면 기본판이다. 광고 문구가 한 줄도 없는 서비스 안내 메일이라
 * 이벤트 블록, (광고), 사업자 정보, 수신 거부 안내를 모두 뺀다. 정보통신망법 제50조에서는 광고가 한 줄이라도 있으면 메일 전체가 광고다.
 */
public final class WelcomeMailRenderer {

    static final String AD_PREFIX = "(광고) ";

    public record Rendered(String subject, String text, String html, List<String> imageIds) {
        AdminMailRenderer.Rendered plain() {
            return new AdminMailRenderer.Rendered(subject, text, html);
        }
    }

    private WelcomeMailRenderer() {}

    /** slot: 넣을 이벤트와 단계. null이면 기본판. */
    public static Rendered render(WelcomeContent c, MailEvent.Slot slot, String name) {
        String who = name == null || name.isBlank() ? "회원" : name.trim();
        boolean marketing = slot != null;
        String subject = c.subject().trim().replace(AdminMailRenderer.NAME_TOKEN, who);
        if (marketing && !subject.startsWith("(광고)")) subject = AD_PREFIX + subject;
        List<String> images = new ArrayList<>(List.of("logo", "hero", "icon-books", "icon-talk", "report", "icon-palette",
                "thumb-robot", "thumb-reporter", "thumb-author"));
        if (marketing) images.addAll(EventBlockRenderer.imageIds(slot.event().block()));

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

        // 이벤트 안내(광고판만)
        if (marketing) {
            row(h, "padding:32px 32px 0", "", EventBlockRenderer.html(slot.event().block(), slot.phase(), who));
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
        return new Rendered(subject, text(c, slot, who), h.toString(), List.copyOf(images));
    }

    /** HTML을 못 보는 메일 앱용 글자 본문. */
    private static String text(WelcomeContent c, MailEvent.Slot slot, String who) {
        boolean marketing = slot != null;
        StringBuilder t = new StringBuilder();
        t.append(plain(c.greetingTitle(), who)).append("\n\n").append(plain(c.intro(), who)).append("\n\n")
                .append(plain(c.benefitsTitle(), who)).append("\n\n")
                .append("■ ").append(plain(c.libraryTitle(), who)).append("\n").append(plain(c.libraryBody(), who)).append("\n")
                .append(plain(c.buttonLabel(), who)).append(": ").append(c.buttonUrl().trim()).append("\n\n")
                .append("■ ").append(plain(c.reportTitle(), who)).append("\n").append(plain(c.reportBody(), who)).append("\n\n")
                .append("■ ").append(plain(c.worksTitle(), who)).append("\n").append(plain(c.worksBody(), who)).append("\n\n");
        if (marketing) t.append(EventBlockRenderer.text(slot.event().block(), slot.phase(), who));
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

    private static String firstSentence(String intro, String who) {
        String p = plain(intro, who).split("\n")[0];
        return p.length() > 90 ? p.substring(0, 90) : p;
    }

}
