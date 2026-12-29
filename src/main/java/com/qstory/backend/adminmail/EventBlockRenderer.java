package com.qstory.backend.adminmail;

import static com.qstory.backend.adminmail.MailHtml.esc;
import static com.qstory.backend.adminmail.MailHtml.img;
import static com.qstory.backend.adminmail.MailHtml.inline;
import static com.qstory.backend.adminmail.MailHtml.plain;
import static com.qstory.backend.adminmail.WelcomeStyle.ACTION;
import static com.qstory.backend.adminmail.WelcomeStyle.BRAND;
import static com.qstory.backend.adminmail.WelcomeStyle.INK;
import static com.qstory.backend.adminmail.WelcomeStyle.LINE;
import static com.qstory.backend.adminmail.WelcomeStyle.SKY;
import static com.qstory.backend.adminmail.WelcomeStyle.SKY_DEEP;
import static com.qstory.backend.adminmail.WelcomeStyle.SKY_LINE;
import static com.qstory.backend.adminmail.WelcomeStyle.TEXT;
import static com.qstory.backend.adminmail.WelcomeStyle.YELLOW;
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
 *   <li>intro: 가운데 정렬 문단. 문단 전체가 **굵게**면 남색 강조 문단
 *   <li>phase.badge: intro 아래 분홍 강조 한 줄. 단계 버튼이 있으면 그 아래에 같은 버튼을 보라 알약으로 한 번 더 둔다(MAIL-02)
 *   <li>schedule: 흰 카드 안 동그라미 요일 목록
 *   <li>outro: 첫 문단은 카드 밖 안내, 나머지는 "4주 뒤" 카드(위쪽 장식은 그림 week-top). 둘째 문단이 카드 제목처럼 크게 나온다.
 *   <li>phase.notice: 노란 티켓. 첫 문단이 큰 제목(**굵게**는 크게 보라색), 점선 아래 흰 카드에 phase.prices(가격표),
 *       phase.periods(기간), 나머지 문단(작은 안내)이 차례로 들어간다. 버튼은 보라 알약.
 *       --- 한 줄 아래 글은 버튼 밑에 작은 글로 나온다
 * </ul>
 *
 * <p>바탕은 피그마처럼 하늘색에서 남색으로 내려가는 그라데이션이다. 그라데이션을 못 그리는 메일 앱(Outlook 등)은 위쪽 표(목록까지)를 하늘색,
 * 아래쪽 표(맺음 글부터)를 진한 파랑으로 칠해 글자가 읽히게 한다. 섹션 끝은 남색이고 다음 섹션은 물결 그림 wave-night로 이어진다.
 * </ul>
 *
 * <p>가입 안내 메일(WelcomeMailRenderer)이 공통 본문 사이에 끼워 넣는다. 나중에 이벤트 안내 캠페인 메일도 같은 이벤트를 이 클래스로 그린다.
 * 블록은 광고다. 이 조각을 넣는 메일은 제목 (광고), 사업자 정보, 수신 거부 안내를 함께 넣어야 한다.
 */
public final class EventBlockRenderer {

    /** 블록 안쪽 폭. 640px 메일에서 하늘색 섹션 좌우 여백 40px를 뺀 카드 폭(시안 560). */
    static final int WIDTH = WelcomeStyle.CARD;

    /** 요일 동그라미 색(바탕, 글자). 목록 순서대로 돌려 쓴다. */
    private static final String[][] DOTS = {{"#d5c5f5", "#40278a"}, {"#bfe4ff", "#184563"}, {"#ffc7a0", "#632806"}};

    private EventBlockRenderer() {}

    /** 블록이 쓰는 시안 기본 그림(cid:welcome-*). 올린 사진은 HTML의 cid:photo-*로 따로 찾는다. */
    public static List<String> imageIds(MailEvent.Block block, MailEvent.Phase phase) {
        return WelcomeMailRenderer.welcomeIds(html(block, phase, ""));
    }

    /** 위쪽 하늘색 그라데이션 바탕. 못 그리는 메일 앱은 하늘색만 칠한다. */
    static final String TOP_BG = "background-color:" + SKY + ";background-image:linear-gradient(180deg," + SKY + " 0%,#87a0fb 100%)";
    /** 아래쪽 남색 그라데이션 바탕. 못 그리는 메일 앱은 BOTTOM_FALLBACK 한 가지로 칠한다(맺음 글이 밝은 글씨라 어두워야 읽힌다). */
    static final String BOTTOM_FALLBACK = "#4c5baa";
    static final String BOTTOM_BG = "background-color:" + BOTTOM_FALLBACK + ";background-image:linear-gradient(180deg,#87a0fb 0%,#788efa 27%,#000621 100%)";
    /** 섹션 끝 색. 다음 섹션 물결 그림(wave-night) 위쪽 색과 같다. */
    static final String NIGHT = "#000621";

    private static final String PRICE_INK = "#3f3846";
    private static final String MUTED = "#766b80";
    private static final String RED = "#fa5252";
    private static final String DIVIDER = "#d6cedf";
    private static final String INTRO_DEEP = "#184563";

    /**
     * 표 두 개로 된 섹션. 640px 메일 폭 칸(td)에 여백 없이 넣는다. 위 표는 머리 라벨부터 목록까지, 아래 표는 맺음 글부터 티켓까지다.
     * 바탕을 둘로 나눈 건 그라데이션을 못 그리는 메일 앱에서도 위는 밝게, 아래는 어둡게 칠하려는 것이다.
     */
    public static String html(MailEvent.Block b, MailEvent.Phase phase, String who) {
        StringBuilder in = new StringBuilder();
        if (!b.eyebrow().isBlank()) {
            in.append("<table role=\"presentation\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 auto 28px\"><tr>")
                    .append("<td bgcolor=\"").append(SKY_DEEP).append("\" style=\"background:").append(SKY_DEEP)
                    .append(";border-radius:999px;padding:8px 20px;font-size:18px;line-height:26px;font-weight:700;color:#ffffff\">")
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
        // 시안은 이 열의 항목 사이가 모두 28px다. 말풍선 아래 여백 12px에 더해 16px를 띄운다.
        // 사진 그림은 액자 위아래로 17px씩 여유(기울기와 그림자)가 있어 그만큼 덜 띄운다.
        if (!photo.isEmpty()) in.append("<div style=\"padding:0 0 11px\">").append(photo).append("</div>");
        else in.append("<div style=\"height:16px;line-height:16px;font-size:0\">&nbsp;</div>");
        for (String para : paragraphs(b.intro(), who)) in.append(centered(para));
        if (!phase.badge().isBlank()) in.append(badge(phase.badge(), who));
        if (phase.hasButton()) {
            in.append("<div style=\"padding:0 0 28px\">")
                    .append(WelcomeStyle.pill(phase.buttonLabel(), buttonHref(phase.buttonUrl()), who, ACTION, "#ffffff")).append("</div>");
        }
        if (!b.schedule().isEmpty()) in.append("<div>").append(schedule(b.schedule(), who)).append("</div>");

        StringBuilder low = new StringBuilder();
        List<String> outro = paragraphs(b.outro(), who);
        if (!outro.isEmpty()) {
            low.append(p(outro.get(0), "margin:0 0 11px;font-size:18px;line-height:28px;color:#f3f0f7;text-align:center", "#ffffff"));
        }
        if (outro.size() > 1) low.append("<div style=\"padding:0 0 28px\">").append(week(outro.subList(1, outro.size()))).append("</div>");
        else low.append("<div style=\"height:12px;line-height:12px;font-size:0\">&nbsp;</div>");
        if (hasTicket(phase)) low.append(ticket(phase, who));

        return table(" bgcolor=\"" + SKY + "\"", TOP_BG, "<tr><td style=\"padding:40px 40px 8px\">" + in + "</td></tr>")
                + table(" bgcolor=\"" + BOTTOM_FALLBACK + "\"", BOTTOM_BG, "<tr><td style=\"padding:20px 40px 80px\">" + low + "</td></tr>");
    }

    static boolean hasTicket(MailEvent.Phase phase) {
        return !phase.notice().isBlank() || phase.hasButton() || !phase.prices().isEmpty() || !phase.periods().isEmpty();
    }

    /** intro 아래 분홍 강조 한 줄(피그마 MAIL-02 "1월 3일까지 사전 신청하면 최대 10,000원 할인!"). */
    private static String badge(String text, String who) {
        return "<table role=\"presentation\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 auto 28px\"><tr>"
                + "<td bgcolor=\"#ffe0e8\" align=\"center\" style=\"background:#ffe0e8;border-radius:16px;padding:10px 24px;font-size:22px;line-height:32px;"
                + "font-weight:800;color:#bc3857;letter-spacing:-0.3px\">" + inline(text, who, "#bc3857") + "</td></tr></table>";
    }

    /** icon 값대로 사진 자리. 시안 사진은 테이프 붙인 폴라로이드가 그림에 들어 있다. */
    private static String photo(String icon) {
        if (MailEvent.ICON_SNOW.equals(icon)) return img("winter-photo", "눈 덮인 산에서 그림책을 든 큐돌이", 520, 390);
        if (icon.isEmpty()) return "";
        return "<table role=\"presentation\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#ffffff\""
                + " style=\"margin:0 auto;background:#ffffff;border-radius:22px\"><tr><td style=\"padding:14px\">"
                + "<img src=\"cid:photo-" + icon + "\" alt=\"\" width=\"420\" style=\"display:block;width:100%;max-width:420px;height:auto;"
                + "border:0;outline:none;border-radius:16px\"></td></tr></table>";
    }

    /** 가운데 정렬 문단. 문단 전체가 **굵게**면 남색 강조, 아니면 본문 회색에 굵게는 진한 글씨. */
    private static String centered(String para) {
        if (WelcomeStyle.wholeBold(para)) {
            return p(para.replace("**", ""), "margin:0 0 28px;font-size:20px;line-height:30px;font-weight:700;color:" + INTRO_DEEP + ";text-align:center", INTRO_DEEP);
        }
        return p(para, "margin:0 0 28px;font-size:18px;line-height:28px;color:" + TEXT + ";text-align:center", INK);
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
        return "<div style=\"font-size:0;line-height:0\">" + img("week-top", "", WIDTH, 223) + "</div>"
                + table(" bgcolor=\"#ffffff\"", "background:#ffffff;border:3px solid " + SKY_LINE + ";border-top:0;border-radius:0 0 32px 32px",
                        "<tr><td style=\"padding:0 9px 9px\">" + table("", "border:1.5px dashed " + SKY_LINE + ";border-top:0;border-radius:0 0 20px 20px",
                                "<tr><td align=\"center\" style=\"padding:0 18px 6px\">" + body + "</td></tr>") + "</td></tr>");
    }

    /**
     * 노란 티켓(피그마 MAIL-02 3164:10253). 첫 문단이 제목이고, 아래 내용이 있으면 점선(그림 ticket-notch, 양옆 홈은 투명)으로 나눈다.
     * 점선 아래에 흰 카드(가격표, 기간, 나머지 문단), 보라 버튼, --- 아래 작은 글이 차례로 온다. 제목 줄 양옆 위에 흰 눈송이를 둔다.
     */
    private static String ticket(MailEvent.Phase phase, String who) {
        String[] split = splitNotice(phase.notice());
        List<String> paras = paragraphs(split[0], who);
        List<String> below = paragraphs(split[1], who);
        String head = paras.isEmpty() ? "" : paras.get(0);
        String card = card(phase, paras.subList(Math.min(1, paras.size()), paras.size()), who);
        StringBuilder rest = new StringBuilder(card);
        if (phase.hasButton()) {
            rest.append("<div style=\"padding:").append(card.isEmpty() ? "0" : "28px 0 0").append("\">")
                    .append(WelcomeStyle.pill(phase.buttonLabel(), buttonHref(phase.buttonUrl()), who, ACTION, "#ffffff")).append("</div>");
        }
        for (String para : below) {
            rest.append(p(para, "margin:16px 0 0;font-size:15px;line-height:22px;color:" + TEXT + ";text-align:center", INK));
        }
        String yellow = "bgcolor=\"" + YELLOW + "\" style=\"background:" + YELLOW + ";";
        StringBuilder t = new StringBuilder();
        if (!head.isEmpty()) {
            // 첫 줄만 양옆 눈송이 사이에 두고, 둘째 줄부터는 티켓 폭 전체를 쓴다. 큰 글씨 줄(최대 10,000원 할인돼요.)이 한 줄에 들어가게 하려는 것이다.
            int nl = head.indexOf('\n');
            String first = nl < 0 ? head : head.substring(0, nl);
            String more = nl < 0 ? "" : head.substring(nl + 1);
            String headStyle = ";font-size:28px;line-height:40px;font-weight:800;color:" + INK + ";letter-spacing:-0.4px\">";
            String bottomPad = rest.isEmpty() ? "36px" : "12px";
            String rows = "<tr>"
                    + "<td width=\"72\" valign=\"top\" style=\"padding:28px 0 0 36px;font-size:0;line-height:0\">" + img("ticket-flake-white-l", "", 36, 36) + "</td>"
                    + "<td align=\"center\" style=\"padding:36px 0 " + (more.isEmpty() ? bottomPad : "0") + headStyle
                    + bigHead(first) + "</td>"
                    + "<td width=\"66\" valign=\"top\" style=\"padding:30px 36px 0 0;font-size:0;line-height:0\">" + img("ticket-flake-white-r", "", 30, 30) + "</td>"
                    + "</tr>";
            if (!more.isEmpty()) {
                // 둘째 줄부터는 시안대로 한 단계 큰 글씨(30/68)다. 굵게 쓴 부분은 48px 보라색이다.
                rows += "<tr><td colspan=\"3\" align=\"center\" style=\"padding:0 16px " + bottomPad
                        + headStyle.replace("font-size:28px;line-height:40px", "font-size:30px;line-height:68px") + bigHead(more) + "</td></tr>";
            }
            t.append("<tr><td ").append(yellow).append("border-radius:").append(rest.isEmpty() ? "32px" : "32px 32px 0 0").append(";padding:0\">")
                    .append(table("", "", rows))
                    .append("</td></tr>");
            if (!rest.isEmpty()) t.append("<tr><td style=\"font-size:0;line-height:0\">").append(img("ticket-notch", "", WIDTH, 32)).append("</td></tr>");
        }
        if (!rest.isEmpty()) {
            t.append("<tr><td ").append(yellow).append(head.isEmpty() ? "border-radius:32px;padding:36px 40px" : "border-radius:0 0 32px 32px;padding:12px 40px 36px")
                    .append("\">").append(rest).append("</td></tr>");
        }
        return table("", "", t.toString());
    }

    /** 티켓 제목 줄. 굵게 쓴 부분은 보라색 큰 글씨다. */
    private static String bigHead(String s) {
        return MailHtml.format(s, BRAND).replace(STRONG_BRAND, BIG_BRAND);
    }

    private static final String STRONG_BRAND ="<strong style=\"color:" + BRAND + ";font-weight:800\">";
    private static final String BIG_BRAND = "<strong style=\"color:" + BRAND + ";font-weight:800;font-size:48px;line-height:68px;letter-spacing:-1px\">";

    /** 티켓 안 흰 카드. 가격표, 구분선, 기간, 작은 안내 문단 순서. 다 비면 빈 글자. */
    private static String card(MailEvent.Phase phase, List<String> notes, String who) {
        StringBuilder c = new StringBuilder();
        for (int i = 0; i < phase.prices().size(); i++) {
            MailEvent.Price row = phase.prices().get(i);
            String left = "<div style=\"font-size:20px;line-height:28px;font-weight:800;color:" + PRICE_INK + "\">" + inline(row.name(), who, PRICE_INK) + "</div>"
                    + (row.discount().isBlank() ? "" : "<div style=\"font-size:16px;line-height:24px;font-weight:700;color:" + BRAND + "\">"
                    + inline(row.discount(), who, BRAND) + "</div>");
            String right = (row.list().isBlank() ? "" : "<td valign=\"middle\" style=\"padding:0 8px 0 0;font-size:20px;line-height:30px;color:" + MUTED
                    + ";text-decoration:line-through;white-space:nowrap\">" + inline(row.list(), who, MUTED) + "</td>"
                    + "<td width=\"24\" valign=\"middle\" style=\"padding:0 8px 0 0;font-size:0;line-height:0\">" + img("price-arrow", "", 24, 24) + "</td>")
                    + "<td valign=\"middle\" style=\"font-size:36px;line-height:48px;font-weight:800;color:" + BRAND + ";letter-spacing:-0.5px;white-space:nowrap\">"
                    + inline(row.sale(), who, BRAND) + "</td>";
            c.append(table("", i == 0 ? "" : "margin:16px 0 0", "<tr><td valign=\"middle\">" + left + "</td><td align=\"right\" valign=\"middle\">"
                    + "<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>" + right + "</tr></table></td></tr>"));
        }
        boolean after = !phase.periods().isEmpty() || !notes.isEmpty();
        if (!phase.prices().isEmpty() && after) {
            c.append("<div style=\"height:1px;line-height:1px;font-size:0;background:").append(DIVIDER).append(";margin:20px 0\">&nbsp;</div>");
        }
        for (int i = 0; i < phase.periods().size(); i++) {
            MailEvent.Period row = phase.periods().get(i);
            c.append(table("", i == 0 ? "" : "margin:8px 0 0", "<tr><td valign=\"middle\" style=\"font-size:18px;line-height:28px;font-weight:700;color:" + PRICE_INK + "\">"
                    + inline(row.label(), who, PRICE_INK) + "</td><td align=\"right\" valign=\"middle\" style=\"font-size:20px;line-height:30px;font-weight:800;color:"
                    + RED + ";white-space:nowrap\">" + inline(row.value(), who, RED) + "</td></tr>"));
        }
        for (int i = 0; i < notes.size(); i++) {
            c.append(p(notes.get(i), "margin:" + (i == 0 && c.length() > 0 ? "20px" : "0") + " 0 " + (i == notes.size() - 1 ? "0" : "8px")
                    + ";font-size:16px;line-height:26px;font-weight:700;color:" + INK + ";text-align:center", BRAND));
        }
        if (c.length() == 0) return "";
        return table(" bgcolor=\"#ffffff\"", "background:#ffffff;border-radius:24px", "<tr><td style=\"padding:24px\">" + c + "</td></tr>");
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
        if (!phase.badge().isBlank()) t.append(plain(phase.badge(), who)).append("\n\n");
        if (!b.schedule().isEmpty()) {
            for (MailEvent.ScheduleItem item : b.schedule()) {
                t.append(item.label().strip()).append("  ").append(plain(item.text(), who).replace("\n", " ")).append("\n");
            }
            t.append("\n");
        }
        if (!b.outro().isBlank()) t.append(plain(b.outro(), who)).append("\n\n");
        String[] notice = splitNotice(phase.notice());
        if (!notice[0].isBlank()) t.append(plain(notice[0], who)).append("\n");
        for (MailEvent.Price row : phase.prices()) {
            t.append("- ").append(row.name()).append(row.discount().isBlank() ? "" : " (" + row.discount() + ")").append(": ")
                    .append(row.list().isBlank() ? "" : row.list() + " → ").append(row.sale()).append("\n");
        }
        for (MailEvent.Period row : phase.periods()) t.append("- ").append(row.label()).append(": ").append(row.value()).append("\n");
        if (phase.hasButton()) t.append(plain(phase.buttonLabel(), who)).append(": ").append(buttonHref(phase.buttonUrl())).append("\n");
        if (!notice[1].isBlank()) t.append(plain(notice[1], who)).append("\n");
        if (hasTicket(phase)) t.append("\n");
        return t.toString();
    }
}
