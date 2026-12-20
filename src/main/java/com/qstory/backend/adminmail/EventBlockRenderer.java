package com.qstory.backend.adminmail;

import static com.qstory.backend.adminmail.MailHtml.button;
import static com.qstory.backend.adminmail.MailHtml.esc;
import static com.qstory.backend.adminmail.MailHtml.img;
import static com.qstory.backend.adminmail.MailHtml.inline;
import static com.qstory.backend.adminmail.MailHtml.lines;
import static com.qstory.backend.adminmail.MailHtml.paras;
import static com.qstory.backend.adminmail.MailHtml.plain;

import java.util.List;

/**
 * 이벤트 안내 블록 한 개(MailEvent.Block + 단계 문구·버튼)를 메일 HTML 조각과 글자 본문으로 만든다.
 *
 * <p>가입 안내 메일(WelcomeMailRenderer)이 공통 본문 사이에 끼워 넣는다. 나중에 이벤트 안내 캠페인 메일도 같은 이벤트를 이 클래스로 그린다.
 * 블록은 광고다. 이 조각을 넣는 메일은 제목 (광고), 사업자 정보, 수신 거부 안내를 함께 넣어야 한다.
 */
public final class EventBlockRenderer {

    private static final String BLUE = "#2a4cb4";
    /** 블록 안쪽 폭. 가입 안내 메일 본문 칸(536px)에서 상자 안 여백 26px씩을 뺀다. */
    static final int WIDTH = MailHtml.WELCOME_WIDTH - 52;

    private EventBlockRenderer() {}

    /** 블록이 쓰는 시안 기본 그림(cid:welcome-*). 눈송이를 골랐을 때만. 올린 사진은 HTML의 cid:photo-*로 따로 찾는다. */
    public static List<String> imageIds(MailEvent.Block block) {
        return MailEvent.ICON_SNOW.equals(block.icon()) ? List.of("snow") : List.of();
    }

    /** 표 하나로 된 블록. 바깥 칸(td) 안에 그대로 넣는다. 단계 버튼이 없으면 버튼 없이 그린다. */
    public static String html(MailEvent.Block b, MailEvent.Phase phase, String who) {
        StringBuilder box = new StringBuilder()
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#eef3fd\"")
                .append(" style=\"background:#eef3fd;border-radius:16px\"><tr>")
                .append("<td style=\"padding:26px 26px 14px\">")
                // 그림은 제목 줄 오른쪽에만 둔다. 본문까지 옆 칸을 차지하면 좁은 화면에서 글줄이 너무 짧아진다.
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr><td valign=\"top\">");
        if (!b.eyebrow().isBlank()) {
            box.append("<div style=\"font-size:14px;font-weight:700;color:#4669d1;margin:0 0 6px\">").append(inline(b.eyebrow(), who)).append("</div>");
        }
        box.append("<div style=\"font-size:22px;line-height:1.45;font-weight:800;color:").append(BLUE).append(";margin:0 0 14px\">")
                .append(lines(b.title(), who)).append("</div></td>");
        if (MailEvent.ICON_SNOW.equals(b.icon())) {
            box.append("<td width=\"44\" valign=\"top\" align=\"right\">").append(img("snow", "", 36, 37)).append("</td>");
        } else if (!b.icon().isEmpty()) {
            // 올린 사진을 그림으로 고르면 눈송이보다 조금 넓은 칸에 맞춘다.
            box.append("<td width=\"64\" valign=\"top\" align=\"right\"><img src=\"cid:photo-").append(b.icon())
                    .append("\" alt=\"\" width=\"56\" style=\"display:block;width:56px;max-width:56px;height:auto;border:0;outline:none\"></td>");
        }
        box.append("</tr></table>").append(paras(b.intro(), who, BLUE, WIDTH));
        if (!b.schedule().isEmpty()) {
            box.append("<p style=\"margin:0 0 12px;font-size:15px;line-height:1.75;color:").append(MailHtml.TEXT).append("\">");
            for (int i = 0; i < b.schedule().size(); i++) {
                MailEvent.ScheduleItem item = b.schedule().get(i);
                if (i > 0) box.append("<br>");
                box.append("<strong style=\"color:").append(BLUE).append(";font-weight:800\">").append(esc(item.label().strip()))
                        .append("</strong>　").append(inline(item.text(), who, BLUE));
            }
            box.append("</p>");
        }
        box.append(paras(b.outro(), who, BLUE, WIDTH));
        if (!phase.notice().isBlank() || phase.hasButton()) {
            box.append("<div style=\"border-top:1px solid #d5e0f8;margin:6px 0 16px;font-size:0;line-height:0\">&nbsp;</div>")
                    .append(paras(phase.notice(), who, BLUE, WIDTH));
        }
        if (phase.hasButton()) {
            box.append("<div style=\"padding:4px 0 12px\">").append(button(phase.buttonLabel(), phase.buttonUrl(), who)).append("</div>");
        }
        return box.append("</td></tr></table>").toString();
    }

    /** HTML을 못 보는 메일 앱용. 끝에 빈 줄 하나가 붙는다. */
    public static String text(MailEvent.Block b, MailEvent.Phase phase, String who) {
        StringBuilder t = new StringBuilder("■ ");
        if (!b.eyebrow().isBlank()) t.append(plain(b.eyebrow(), who)).append("\n");
        t.append(plain(b.title(), who)).append("\n\n");
        if (!b.intro().isBlank()) t.append(plain(b.intro(), who)).append("\n\n");
        if (!b.schedule().isEmpty()) {
            for (MailEvent.ScheduleItem item : b.schedule()) {
                t.append(item.label().strip()).append("  ").append(plain(item.text(), who)).append("\n");
            }
            t.append("\n");
        }
        if (!b.outro().isBlank()) t.append(plain(b.outro(), who)).append("\n\n");
        if (!phase.notice().isBlank()) t.append(plain(phase.notice(), who)).append("\n");
        if (phase.hasButton()) t.append(plain(phase.buttonLabel(), who)).append(": ").append(phase.buttonUrl().trim()).append("\n");
        if (!phase.notice().isBlank() || phase.hasButton()) t.append("\n");
        return t.toString();
    }
}
