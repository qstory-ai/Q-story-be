package com.qstory.backend.adminmail;

import static com.qstory.backend.adminmail.MailHtml.esc;
import static com.qstory.backend.adminmail.MailHtml.img;
import static com.qstory.backend.adminmail.MailHtml.inline;
import static com.qstory.backend.adminmail.MailHtml.plain;
import static com.qstory.backend.adminmail.WelcomeStyle.ACTION;
import static com.qstory.backend.adminmail.WelcomeStyle.BODY;
import static com.qstory.backend.adminmail.WelcomeStyle.BRAND;
import static com.qstory.backend.adminmail.WelcomeStyle.HIGHLIGHT;
import static com.qstory.backend.adminmail.WelcomeStyle.INK;
import static com.qstory.backend.adminmail.WelcomeStyle.LINE;
import static com.qstory.backend.adminmail.WelcomeStyle.SKY;
import static com.qstory.backend.adminmail.WelcomeStyle.SKY_DEEP;
import static com.qstory.backend.adminmail.WelcomeStyle.SKY_LINE;
import static com.qstory.backend.adminmail.WelcomeStyle.TEXT;
import static com.qstory.backend.adminmail.WelcomeStyle.multi;
import static com.qstory.backend.adminmail.WelcomeStyle.p;
import static com.qstory.backend.adminmail.WelcomeStyle.table;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 이벤트 안내 블록 한 개(MailEvent.Block + 단계 문구·버튼)를 메일 HTML 조각과 글자 본문으로 만든다.
 * 모양은 피그마 MAIL-01 04 겨울방학 그림책 모험대 섹션이다(하늘색 바탕).
 *
 * <p>블록 칸이 시안의 어느 자리로 가는지:
 * <ul>
 *   <li>eyebrow: 맨 위 남색 알약 라벨
 *   <li>title: 줄마다 말풍선 하나. 왼쪽, 오른쪽을 번갈아 둔다.
 *   <li>icon: snow면 시안의 겨울 사진(폴라로이드), 사진 키면 올린 사진을 흰 액자에, 빈 값이면 사진 없음
 *   <li>intro: 가운데 정렬 문단. 문단 전체가 **굵게**면 남색 강조 문단. 단계 버튼이 있으면 바로 아래에 같은 버튼을 보라 알약으로 한 번 더 둔다(MAIL-02)
 *   <li>schedule: 흰 카드 안 동그라미 요일 목록
 *   <li>outro: 첫 문단은 카드 밖 안내, 나머지는 "4주 뒤" 카드(위쪽 장식은 그림 week-top). 둘째 문단이 카드 제목처럼 크게 나온다.
 *   <li>phase.notice: 보라 티켓. 첫 문단이 큰 제목(**굵게**는 노란색), 나머지는 점선 아래 작은 글. 버튼은 흰 알약.
 *       --- 한 줄 아래 글은 버튼 밑에 옅은 작은 글로 나온다(MAIL-02 "지금은 결제하지 않아요")
 * </ul>
 *
 * <p>가입 안내 메일(WelcomeMailRenderer)이 공통 본문 사이에 끼워 넣는다. 나중에 이벤트 안내 캠페인 메일도 같은 이벤트를 이 클래스로 그린다.
 * 블록은 광고다. 이 조각을 넣는 메일은 제목 (광고), 사업자 정보, 수신 거부 안내를 함께 넣어야 한다.
 */
public final class EventBlockRenderer {

    /** 블록 안쪽 폭. 하늘색 섹션 좌우 여백 24px를 뺀 카드 폭. */
    static final int WIDTH = WelcomeStyle.CARD;

    /** 요일 동그라미 색(바탕, 글자). 목록 순서대로 돌려 쓴다. */
    private static final String[][] DOTS = {{"#d5c5f5", "#40278a"}, {"#bfe4ff", "#184563"}, {"#ffc7a0", "#632806"}};

    private EventBlockRenderer() {}

    /** 블록이 쓰는 시안 기본 그림(cid:welcome-*). 올린 사진은 HTML의 cid:photo-*로 따로 찾는다. */
    public static List<String> imageIds(MailEvent.Block block, MailEvent.Phase phase) {
        return WelcomeMailRenderer.welcomeIds(html(block, phase, ""));
    }

    /** 표 하나로 된 섹션. 600px 메일 폭 칸(td)에 여백 없이 넣는다. 하늘색 바탕 위에 블록을 그리고 맨 아래에 겨울 마을 그림을 둔다. */
    public static String html(MailEvent.Block b, MailEvent.Phase phase, String who) {
        StringBuilder in = new StringBuilder();
        if (!b.eyebrow().isBlank()) {
            in.append("<table role=\"presentation\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 auto 24px\"><tr>")
                    .append("<td bgcolor=\"").append(SKY_DEEP).append("\" style=\"background:").append(SKY_DEEP)
                    .append(";border-radius:999px;padding:8px 18px;font-size:15px;line-height:22px;font-weight:700;color:#ffffff\">")
                    .append(inline(b.eyebrow(), who, "#ffffff")).append("</td></tr></table>");
        }
        String[] bubbles = MailHtml.withoutPhotos(MailHtml.normalize(b.title(), who)).split("\n");
        int n = 0;
        for (String line : bubbles) {
            if (line.isBlank()) continue;
            boolean left = n++ % 2 == 0;
            in.append(table("", "margin:0 0 12px", "<tr><td align=\"" + (left ? "left" : "right") + "\" style=\""
                    + "padding:0 28px\">"
                    + "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr><td bgcolor=\"#ffffff\" style=\"background:#ffffff;"
                    + "border-radius:" + (left ? "28px 28px 28px 4px" : "28px 28px 4px 28px") + ";padding:16px 28px;font-size:28px;line-height:40px;"
                    + "font-weight:800;color:" + INK + ";letter-spacing:-0.4px\">" + MailHtml.format(line.strip(), BRAND)
                    + "</td></tr></table></td></tr>"));
        }
        String photo = photo(b.icon());
        if (!photo.isEmpty()) in.append("<div style=\"padding:20px 0 8px\">").append(photo).append("</div>");
        in.append("<div style=\"height:20px;line-height:20px;font-size:0\">&nbsp;</div>");
        for (String para : paragraphs(b.intro(), who)) in.append(centered(para));
        if (phase.hasButton()) {
            in.append("<div style=\"padding:4px 0 28px\">")
                    .append(WelcomeStyle.pill(phase.buttonLabel(), buttonHref(phase.buttonUrl()), who, ACTION, "#ffffff")).append("</div>");
        }

        if (!b.schedule().isEmpty()) in.append("<div style=\"padding:8px 0 28px\">").append(schedule(b.schedule(), who)).append("</div>");

        List<String> outro = paragraphs(b.outro(), who);
        if (!outro.isEmpty()) in.append(centered(outro.get(0)));
        if (outro.size() > 1) in.append("<div style=\"padding:12px 0 28px\">").append(week(outro.subList(1, outro.size()))).append("</div>");
        else in.append("<div style=\"height:12px;line-height:12px;font-size:0\">&nbsp;</div>");

        if (!phase.notice().isBlank() || phase.hasButton()) in.append(ticket(phase, who));

        return table(" bgcolor=\"" + SKY + "\"", "background:" + SKY,
                "<tr><td style=\"padding:40px 24px 8px\">" + in + "</td></tr>"
                        + "<tr><td style=\"font-size:0;line-height:0\">" + img("village", "눈 덮인 겨울 마을", 600, 258) + "</td></tr>");
    }

    /** icon 값대로 사진 자리. 시안 사진은 테이프 붙인 폴라로이드가 그림에 들어 있다. */
    private static String photo(String icon) {
        if (MailEvent.ICON_SNOW.equals(icon)) return img("winter-photo", "눈 덮인 산에서 그림책을 든 큐돌이", 480, 350);
        if (icon.isEmpty()) return "";
        return "<table role=\"presentation\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#ffffff\""
                + " style=\"margin:0 auto;background:#ffffff;border-radius:22px\"><tr><td style=\"padding:14px\">"
                + "<img src=\"cid:photo-" + icon + "\" alt=\"\" width=\"420\" style=\"display:block;width:100%;max-width:420px;height:auto;"
                + "border:0;outline:none;border-radius:16px\"></td></tr></table>";
    }

    /** 가운데 정렬 문단. 문단 전체가 **굵게**면 남색 강조, 아니면 본문 회색에 굵게는 진한 글씨. */
    private static String centered(String para) {
        if (WelcomeStyle.wholeBold(para)) {
            return p(para.replace("**", ""), "font-size:18px;line-height:28px;font-weight:700;color:" + SKY_DEEP + ";text-align:center", SKY_DEEP);
        }
        return p(para, BODY + ";text-align:center", INK);
    }

    /**
     * 흰 카드 안 요일 목록. 줄마다 표를 따로 둬서 첫 줄 오른쪽에 눈송이, 마지막 줄 오른쪽 아래에 눈 언덕과 나무 그림을 붙인다.
     * 나무 그림은 점선 상자 오른쪽 아래 모서리에 딱 붙도록 상자 안쪽 여백을 오른쪽과 아래만 0으로 둔다.
     */
    private static String schedule(List<MailEvent.ScheduleItem> items, String who) {
        StringBuilder rows = new StringBuilder();
        int last = items.size() - 1;
        for (int i = 0; i < items.size(); i++) {
            MailEvent.ScheduleItem item = items.get(i);
            String[] dot = DOTS[i % DOTS.length];
            String border = i < last ? "border-bottom:1px solid " + LINE : "";
            String side = i == 0
                    ? "<td width=\"90\" valign=\"top\" style=\"padding:6px 0 0;font-size:0;line-height:0\">" + img("week-flake", "", 90, 74) + "</td>"
                    : i == last
                    ? "<td width=\"146\" valign=\"bottom\" style=\"font-size:0;line-height:0\">" + img("week-trees", "", 146, 103) + "</td>"
                    : "";
            String row = "<tr><td width=\"64\" valign=\"middle\" style=\"padding:20px 20px 20px 0\">"
                    + "<div style=\"width:64px;height:64px;line-height:64px;border-radius:32px;background:" + dot[0]
                    + ";color:" + dot[1] + ";text-align:center;font-size:26px;font-weight:800\">" + esc(item.label().strip()) + "</div></td>"
                    + "<td valign=\"middle\" style=\"padding:" + (side.isEmpty() ? "20px 18px 20px 0" : "20px 0")
                    + ";font-size:20px;line-height:30px;font-weight:700;color:" + INK + "\">" + multi(item.text(), who, BRAND) + "</td>"
                    + side + "</tr>";
            rows.append("<tr><td style=\"").append(border).append("\">").append(table("", "", row)).append("</td></tr>");
        }
        return framed(table("", "", rows.toString()), "2px 0 0 18px");
    }

    /** 하늘색 굵은 테두리 안에 점선 테두리가 한 겹 더 있는 흰 카드. 시안은 점선이 바깥 테두리 안쪽 9px에 있다. */
    private static String framed(String inner, String padding) {
        return table(" bgcolor=\"#ffffff\"", "background:#ffffff;border:3px solid " + SKY_LINE + ";border-radius:32px",
                "<tr><td style=\"padding:9px\">" + table("", "border:1.5px dashed " + SKY_LINE + ";border-radius:20px",
                        "<tr><td style=\"padding:" + padding + "\">" + inner + "</td></tr>") + "</td></tr>");
    }

    /** "4주 뒤" 카드. 위쪽(책 읽는 큐돌이, 눈송이, 테두리 윗부분)은 그림이고 아래는 같은 테두리로 이어 그린다. */
    private static String week(List<String> paras) {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < paras.size(); i++) {
            body.append(i == 0
                    ? p(paras.get(i), "font-size:20px;line-height:30px;color:" + INK + ";text-align:center", BRAND)
                    : p(paras.get(i), "font-size:18px;line-height:28px;color:" + TEXT + ";text-align:center", INK));
        }
        // 시안 점선 상자는 바깥 테두리 안쪽 9px에 있다(그림 week-top과 이어지게 맞춘다).
        return "<div style=\"font-size:0;line-height:0\">" + img("week-top", "", WIDTH, 220) + "</div>"
                + table(" bgcolor=\"#ffffff\"", "background:#ffffff;border:3px solid " + SKY_LINE + ";border-top:0;border-radius:0 0 32px 32px",
                        "<tr><td style=\"padding:0 9px 9px\">" + table("", "border:1.5px dashed " + SKY_LINE + ";border-top:0;border-radius:0 0 20px 20px",
                                "<tr><td align=\"center\" style=\"padding:0 18px 6px\">" + body + "</td></tr>") + "</td></tr>");
    }

    /**
     * 보라 티켓. 첫 문단이 제목이고, 아래 글이나 버튼이 있으면 점선(그림 ticket-perf, 양옆 홈 포함)으로 나눈다.
     * 네 귀퉁이 눈송이는 제목 줄과 아래 줄 양옆 칸에 그림으로 넣는다.
     */
    private static String ticket(MailEvent.Phase phase, String who) {
        String[] split = splitNotice(phase.notice());
        List<String> paras = paragraphs(split[0], who);
        List<String> below = paragraphs(split[1], who);
        String head = paras.isEmpty() ? "" : paras.get(0);
        StringBuilder rest = new StringBuilder();
        for (String para : paras.subList(Math.min(1, paras.size()), paras.size())) {
            rest.append(p(para, "font-size:18px;line-height:28px;color:#ffffff;text-align:center", HIGHLIGHT));
        }
        if (phase.hasButton()) {
            rest.append("<div style=\"padding:4px 0 16px\">").append(WelcomeStyle.pill(phase.buttonLabel(), buttonHref(phase.buttonUrl()), who, "#ffffff", ACTION)).append("</div>");
        }
        for (String para : below) {
            rest.append(p(para, "font-size:16px;line-height:24px;color:#d5c5f5;text-align:center", HIGHLIGHT));
        }
        String purple = "bgcolor=\"" + ACTION + "\" align=\"center\" style=\"background:" + ACTION + ";";
        String headStyle = "font-size:28px;line-height:40px;font-weight:800;color:#ffffff;letter-spacing:-0.4px";
        String headHtml = MailHtml.format(head, HIGHLIGHT);
        if (rest.isEmpty()) {
            return table("", "", "<tr><td " + purple + "border-radius:32px;padding:0\">"
                    + table("", "", "<tr>" + flake("tl", "24px 0 0 24px", 86) + "<td align=\"center\" style=\"padding:36px 0;" + headStyle + "\">"
                            + headHtml + "</td>" + flake("tr", "24px 24px 0 0", 86) + "</tr>") + "</td></tr>");
        }
        StringBuilder t = new StringBuilder();
        if (!head.isEmpty()) {
            t.append("<tr><td ").append(purple).append("border-radius:32px 32px 0 0;padding:0\">")
                    .append(table("", "", "<tr>" + flake("tl", "24px 0 0 24px", 86) + "<td align=\"center\" style=\"padding:36px 0 12px;" + headStyle + "\">"
                            + headHtml + "</td>" + flake("tr", "24px 24px 0 0", 86) + "</tr>"))
                    .append("</td></tr>")
                    .append("<tr><td style=\"font-size:0;line-height:0\">").append(img("ticket-perf", "", WIDTH, 32)).append("</td></tr>");
        }
        t.append("<tr><td ").append(purple).append(head.isEmpty() ? "border-radius:32px;padding:0" : "border-radius:0 0 32px 32px;padding:0").append("\">")
                .append(table("", "", "<tr>" + flake("bl", (head.isEmpty() ? "36px" : "12px") + " 0 0 24px", 78)
                        + "<td align=\"center\" style=\"padding:" + (head.isEmpty() ? "36px" : "12px") + " 0 20px\">" + rest + "</td>"
                        + flake("br", (head.isEmpty() ? "36px" : "12px") + " 24px 0 0", 78) + "</tr>"))
                .append("</td></tr>");
        return table("", "", t.toString());
    }

    /** 티켓 귀퉁이 눈송이 칸. 그림은 시안 티켓에서 잘라 낸 76px 폭이고, 칸 여백으로 시안 자리에 맞춘다. */
    private static String flake(String corner, String padding, int height) {
        return "<td width=\"100\" valign=\"top\" style=\"padding:" + padding + ";font-size:0;line-height:0\">"
                + img("ticket-flake-" + corner, "", 76, height) + "</td>";
    }

    /** 메일에서 누른 사람을 따로 세려고 단계 버튼 주소에 붙이는 출처 값. 앱과 랜딩이 사전 신청 출처(entry_from)로 남긴다. */
    static final String ENTRY_FROM = "email";
    private static final Pattern FROM_PARAM = Pattern.compile("[?&]from=");

    /**
     * 단계 버튼 주소에 from=email을 붙인다. 관리자가 이미 from을 넣었거나 http(s) 주소가 아니면 그대로 둔다. # 뒤는 유지한다.
     * utm은 붙이지 않는다. 앱 통계 세션의 utm은 첫 유입 분석에 쓰이는데, 메일을 누를 때마다 email로 덮이면 그 분석이 흐려진다.
     */
    static String buttonHref(String url) {
        String u = url == null ? "" : url.trim();
        if (!(u.startsWith("https://") || u.startsWith("http://"))) return u;
        int hash = u.indexOf('#');
        String base = hash < 0 ? u : u.substring(0, hash);
        String fragment = hash < 0 ? "" : u.substring(hash);
        if (FROM_PARAM.matcher(base).find()) return u;
        String sep = base.contains("?") ? (base.endsWith("?") || base.endsWith("&") ? "" : "&") : "?";
        return base + sep + "from=" + ENTRY_FROM + fragment;
    }

    /** 단계 문구를 --- 한 줄 앞(티켓 본문)과 뒤(버튼 밑 작은 글)로 나눈다. 없으면 뒤는 빈 글자다. */
    static String[] splitNotice(String notice) {
        String[] parts = (notice == null ? "" : notice).replace("\r\n", "\n").split("(?m)^\\s*---\\s*$", 2);
        return new String[] {parts[0], parts.length > 1 ? parts[1] : ""};
    }

    /** 빈 줄로 나눈 문단들. 사진 표시는 지운다(이벤트 블록에는 사진 자리가 icon 하나다). */
    private static List<String> paragraphs(String text, String who) {
        String s = MailHtml.withoutPhotos(MailHtml.normalize(text, who));
        if (s.isBlank()) return List.of();
        return Arrays.stream(s.split("\n{2,}")).map(String::strip).filter(x -> !x.isEmpty()).toList();
    }

    /** HTML을 못 보는 메일 앱용. 끝에 빈 줄 하나가 붙는다. */
    public static String text(MailEvent.Block b, MailEvent.Phase phase, String who) {
        StringBuilder t = new StringBuilder("■ ");
        if (!b.eyebrow().isBlank()) t.append(plain(b.eyebrow(), who)).append("\n");
        t.append(plain(b.title(), who)).append("\n\n");
        if (!b.intro().isBlank()) t.append(plain(b.intro(), who)).append("\n\n");
        if (!b.schedule().isEmpty()) {
            for (MailEvent.ScheduleItem item : b.schedule()) {
                t.append(item.label().strip()).append("  ").append(plain(item.text(), who).replace("\n", " ")).append("\n");
            }
            t.append("\n");
        }
        if (!b.outro().isBlank()) t.append(plain(b.outro(), who)).append("\n\n");
        String[] notice = splitNotice(phase.notice());
        if (!notice[0].isBlank()) t.append(plain(notice[0], who)).append("\n");
        if (phase.hasButton()) t.append(plain(phase.buttonLabel(), who)).append(": ").append(buttonHref(phase.buttonUrl())).append("\n");
        if (!notice[1].isBlank()) t.append(plain(notice[1], who)).append("\n");
        if (!phase.notice().isBlank() || phase.hasButton()) t.append("\n");
        return t.toString();
    }
}
