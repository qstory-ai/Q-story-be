package com.qstory.backend.adminmail;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 자동 메일의 HTML 본문. 피그마 '웰컴 메일' 페이지의 MAIL-06A(3378:223, 가입 인증번호), MAIL-06B(3378:257, 사전 신청 인증번호),
 * MAIL-03(3168:7167·3559:7934, 사전 신청 완료), MAIL-04(3168:7304·3559:8013, 1월 4일 할인 구매 안내),
 * MAIL-05(3168:7451·3559:8120, 이용권 열림)를 메일용 표로 옮겼다. 03·04·05는 기본형과 프리미엄 시안이 따로 있어 고른 상품에 맞춰 그린다.
 *
 * <p>글은 칸(SystemMailSlots)에서 온다. 관리자가 칸을 고치면 SystemMailTemplates가 저장된 칸 값을 넘긴다.
 * 디자인(색, 간격, 그림, 표의 항목 이름, 가격)은 코드에 고정이다. 받는 쪽이 HTML을 못 보면 칸 값으로 만든 글자 본문이 나온다.
 *
 * <p>그림은 src/main/resources/mail/system에 있고 cid:system-{이름}으로 붙는다. 메일마다 실제로 쓴 그림만 붙인다.
 */
public final class SystemMailHtml {

    /** HTML 본문과 거기에 붙일 그림(cid 이름 → 파일). */
    public record Rendered(String html, Map<String, AdminMailSender.Image> inline) {}

    static final String FONT = MailHtml.FONT;
    static final String INK = "#27222d";
    static final String TEXT = "#5a5062";
    static final String MUTED = "#766b80";
    static final String BRAND = "#6340c0";
    static final String ACTION = "#7550d3";
    static final String SKY = "#bfe4ff";
    static final String SKY_LINE = "#97d2fd";
    static final String NAVY = "#184563";
    static final String LINE = "#e8e2ee";
    static final String LETTER = "#f5f1fd";
    static final String CODE_BG = "#ddf1ff";
    static final String CARD = "#f1f3f4";
    static final String GOLD = "#ffdb5c";
    static final String HELP_MAIL = "qstoryai@gmail.com";

    private static final Map<String, String> FILES = Map.ofEntries(
            Map.entry("logo", "logo.png"), Map.entry("prereg-header", "prereg-header.jpg"), Map.entry("wave-sky", "wave-sky.png"),
            Map.entry("prereg-village", "prereg-village.jpg"), Map.entry("footer-logo", "footer-logo.png"),
            Map.entry("order-paid-header", "order-paid-header.jpg"), Map.entry("order-paid-cover", "order-paid-cover.jpg"),
            Map.entry("purchase-guide-header", "purchase-guide-header.jpg"),
            Map.entry("purchase-guide-village", "purchase-guide-village.jpg"),
            Map.entry("icon-arrow", "icon-arrow.png"), Map.entry("icon-arrow-down", "icon-arrow-down.png"),
            Map.entry("icon-check", "icon-check.png"),
            Map.entry("guide-ticket-notch", "guide-ticket-notch.png"),
            Map.entry("guide-flake-36", "guide-flake-36.png"), Map.entry("guide-flake-30", "guide-flake-30.png"),
            Map.entry("guide-flake-24", "guide-flake-24.png"), Map.entry("guide-flake-20", "guide-flake-20.png"));
    private static volatile Map<String, AdminMailSender.Image> loaded;

    private SystemMailHtml() {}

    /**
     * 메일 종류에 맞는 HTML. slots는 칸 값(SystemMailSlots, 빠진 칸은 기본값), values는 자리표시 값({코드} 등)이다.
     * 칸 글은 자리표시를 바꾼 뒤 이스케이프하고 줄바꿈을 br로 바꾼다. product는 고른 상품(BASIC·PREMIUM)이고
     * 사전신청 완료·할인 구매 안내·이용권 열림 메일이 쓴다. purchaseMailOptIn은 지금 HTML에서 쓰지 않는다(시안에 줄이 없다).
     */
    public static Rendered render(SystemMail kind, Map<String, String> slots, Map<String, String> values,
            String product, boolean purchaseMailOptIn) {
        Map<String, String> s = SystemMailSlots.merge(kind, slots);
        return switch (kind) {
            case EMAIL_VERIFICATION, WINTER_PREREG_CODE -> code(kind, s, values);
            case PASSWORD_RESET -> passwordReset(kind, s, values);
            case WINTER_PREREG_CONFIRMED -> preregConfirmed(kind, s, values, product, purchaseMailOptIn);
            case WINTER_ORDER_PAID -> orderPaid(kind, s, values, product);
            case WINTER_PURCHASE_GUIDE -> purchaseGuide(kind, s, values, product);
            default -> throw new IllegalArgumentException("no html for " + kind.key());
        };
    }

    /** MAIL-06A·06B. */
    private static Rendered code(SystemMail kind, Map<String, String> s, Map<String, String> v) {
        Slot slot = new Slot(kind, s, v);
        String box = "<div style=\"font-size:64px;line-height:76px;font-weight:700;color:" + BRAND
                + ";letter-spacing:6px;font-family:" + FONT + "\">" + slot.html("code") + "</div>"
                + "<div style=\"margin-top:8px;font-size:16px;line-height:24px;font-weight:500;color:" + NAVY + "\">"
                + slot.html("validity") + "</div>";
        return boxed(slot, box, "");
    }

    /**
     * 비밀번호 재설정. 가입 인증번호 메일(MAIL-06A) 틀을 그대로 쓰고 번호 자리에 보라 버튼을 둔다.
     * 버튼 주소는 {링크} 값이라 관리자가 칸을 고쳐도 빠지지 않는다. 상자 아래 fallback 칸에 주소를 글로도 둔다.
     */
    private static Rendered passwordReset(SystemMail kind, Map<String, String> s, Map<String, String> v) {
        Slot slot = new Slot(kind, s, v);
        String href = esc(v.getOrDefault("링크", ""));
        // 버튼 표는 글자 폭만큼만. table()은 width 100%라 따로 쓴다.
        String box = "<table role=\"presentation\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"margin:0 auto\">"
                + "<tr><td align=\"center\" bgcolor=\"" + BRAND + "\" style=\"background:" + BRAND + ";border-radius:999px\">"
                + "<a href=\"" + href + "\" target=\"_blank\" style=\"display:inline-block;padding:18px 44px;font-size:22px;"
                + "line-height:30px;font-weight:700;color:#ffffff;text-decoration:none;border-radius:999px;font-family:" + FONT + "\">"
                + slot.html("button") + "</a></td></tr></table>"
                + "<div style=\"margin-top:16px;font-size:16px;line-height:24px;font-weight:500;color:" + NAVY + "\">"
                + slot.html("validity") + "</div>";
        String fallback = "<div style=\"height:24px;line-height:24px;font-size:0\">&nbsp;</div>"
                + "<p style=\"margin:0;font-size:14px;line-height:22px;color:" + MUTED + ";word-break:break-all\">"
                + slot.html("fallback") + "</p>";
        return boxed(slot, box, fallback);
    }

    /** 인증번호·재설정 메일 공통 틀. 로고, 머리말, 안내 문장, 하늘색 상자(box), 상자 아래 덧붙임(afterBox), 주의 문구, 맺음말. */
    private static Rendered boxed(Slot slot, String box, String afterBox) {
        StringBuilder h = open(slot.plain("title"), slot.plain("preheader"));
        h.append("<tr><td class=\"sm-px\" style=\"padding:44px 48px 40px\">")
                .append(img("logo", "Q-Story", 144, 53, "margin:0"))
                .append("<div style=\"height:40px;line-height:40px;font-size:0\">&nbsp;</div>")
                .append("<h1 style=\"margin:0;font-size:34px;line-height:46px;font-weight:700;color:").append(INK)
                .append(";letter-spacing:-0.5px\">").append(slot.html("title")).append("</h1>")
                .append("<p style=\"margin:12px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append(slot.html("guide")).append("</p>")
                .append("<div style=\"height:40px;line-height:40px;font-size:0\">&nbsp;</div>")
                .append(table("", "<tr><td align=\"center\" bgcolor=\"" + CODE_BG + "\" style=\"background:" + CODE_BG
                        + ";border-radius:24px;padding:36px 16px 32px;text-align:center\">" + box + "</td></tr>"))
                .append(afterBox)
                .append("<div style=\"height:40px;line-height:40px;font-size:0\">&nbsp;</div>")
                .append("<p style=\"margin:0;font-size:16px;line-height:26px;color:").append(TEXT).append("\">")
                .append(slot.html("notice")).append("</p>")
                .append("<div style=\"height:40px;line-height:40px;font-size:0\">&nbsp;</div>")
                .append("<div style=\"border-top:1px solid ").append(LINE).append(";padding-top:24px;font-size:14px;line-height:22px;color:")
                .append(MUTED).append("\">").append(slot.linked("footer", MUTED)).append("</div>")
                .append("</td></tr>");
        return close(h, List.of("logo"));
    }

    /**
     * MAIL-03. 신청 내역 카드의 이용권 구성과 두 가격은 고른 상품(BASIC·PREMIUM)에서 정한다. 상품을 안 골랐으면 두 상품 가격을 다 쓴다.
     * 두 링크는 {링크}(사전 신청 내역)로 간다.
     */
    private static Rendered preregConfirmed(SystemMail kind, Map<String, String> s, Map<String, String> v,
            String product, boolean purchaseMailOptIn) {
        Slot slot = new Slot(kind, s, v);
        SystemMailSlots.Product p = SystemMailSlots.product(product);
        StringBuilder h = open("그림책 모험대 사전 신청 완료", slot.plain("preheader"));
        String href = esc(v.getOrDefault("링크", ""));

        // 01 머리 그림. 로고, 제목, 큐돌이 사진, 아래 물결까지 한 장이다.
        h.append("<tr><td bgcolor=\"").append(SKY).append("\" style=\"padding:0;background:").append(SKY).append(";font-size:0;line-height:0\">")
                .append(img("prereg-header", "그림책 모험대 사전 신청 완료!", 640, 688, "")).append("</td></tr>");

        // 02 신청 내역
        String rows = row("신청 이메일", "<span style=\"word-break:break-all\">" + esc(v.getOrDefault("이메일", "")) + "</span>");
        if (p == null) {
            rows += row("이용권", slot.html("pass"))
                    + row("일반 구매가", nowrap("기본형 " + SystemMailSlots.BASIC.list()) + "<br>" + nowrap("프리미엄 " + SystemMailSlots.PREMIUM.list()))
                    + row("사전 신청자 구매가", nowrap("기본형 " + SystemMailSlots.BASIC.sale()) + "<br>"
                            + nowrap("프리미엄 " + SystemMailSlots.PREMIUM.sale()));
        } else {
            rows += row("이용권", slot.html("pass") + " " + p.name())
                    + row("이용권 구성", p.makeup())
                    + row("일반 구매가", nowrap(p.list()))
                    + row("사전 신청자 구매가", nowrap(p.sale()));
        }
        String card = "<tr><td class=\"sm-card\" style=\"padding:36px 32px\">"
                + "<div style=\"font-size:26px;line-height:36px;font-weight:800;color:" + INK + "\">" + slot.html("cardTitle") + "</div>"
                + table("style=\"margin-top:8px\"", rows)
                + "</td></tr>";
        h.append("<tr><td class=\"sm-px\" style=\"padding:48px 40px 64px;text-align:center\">")
                .append("<h1 style=\"margin:0;font-size:32px;line-height:42px;font-weight:800;color:").append(INK)
                .append(";letter-spacing:-0.5px\">").append(slot.html("thanks")).append("</h1>")
                .append("<p style=\"margin:24px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append(slot.html("intro")).append("</p>")
                .append("<div style=\"height:24px;line-height:24px;font-size:0\">&nbsp;</div>")
                .append(table("bgcolor=\"" + CARD + "\" style=\"background:" + CARD + ";border-radius:32px;text-align:left\"", card))
                .append("</td></tr>");

        // 03 첫 모험 안내
        h.append("<tr><td style=\"padding:0;font-size:0;line-height:0\">").append(img("wave-sky", "", 640, 24, "")).append("</td></tr>")
                .append("<tr><td bgcolor=\"").append(SKY).append("\" class=\"sm-px\" style=\"background:").append(SKY).append(";padding:40px 40px 28px;text-align:center\">")
                .append("<h2 style=\"margin:0;font-size:32px;line-height:42px;font-weight:800;color:").append(NAVY)
                .append(";letter-spacing:-0.5px\">").append(slot.html("meetTitle")).append("</h2>")
                .append("<div style=\"height:28px;line-height:28px;font-size:0\">&nbsp;</div>")
                .append(table("bgcolor=\"#ffffff\" style=\"background:#ffffff;border:3px solid " + SKY_LINE + ";border-radius:32px;text-align:left\"",
                        "<tr><td class=\"sm-card\" style=\"padding:8px 32px\">"
                                + table("", step("1", false, "#d5c5f5", "#512fa8", INK, slot.html("step1Title"), slot.html("step1Text"))
                                        + step("2", true, SKY, NAVY, INK, slot.html("step2Title"), slot.html("step2Text"))
                                        + step("3", true, "#ffc7a0", "#632806", INK, slot.html("step3Title"), slot.html("step3Text")))
                                + "</td></tr>"))
                .append("</td></tr>")
                .append("<tr><td bgcolor=\"").append(SKY).append("\" style=\"padding:0;background:").append(SKY).append(";font-size:0;line-height:0\">")
                .append(img("prereg-village", "", 640, 274, "")).append("</td></tr>");

        // 04 도움말
        String linkStyle = "color:" + BRAND + ";font-weight:700;text-decoration:underline";
        h.append("<tr><td class=\"sm-px\" style=\"padding:56px 40px\">")
                .append("<h2 style=\"margin:0;font-size:26px;line-height:36px;font-weight:800;color:").append(INK).append("\">")
                .append(slot.html("helpTitle")).append("</h2>")
                .append("<p style=\"margin:16px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append(slot.linked("helpText", TEXT)).append("</p>")
                .append("<p style=\"margin:20px 0 0;font-size:18px;line-height:28px\">")
                .append("<a href=\"").append(href).append("\" target=\"_blank\" style=\"").append(linkStyle).append("\">")
                .append(slot.html("settingsLink")).append("</a>")
                .append("&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;")
                .append("<a href=\"").append(href).append("\" target=\"_blank\" style=\"").append(linkStyle).append("\">")
                .append(slot.html("cancelLink")).append("</a></p>")
                .append("</td></tr>");

        footer(h, slot, "");
        return close(h, List.of("prereg-header", "wave-sky", "prereg-village", "footer-logo"));
    }

    /**
     * MAIL-05. 구매 내역 값(주문번호, 상품, 계정, 기간, 할인, 금액, 실물책)은 주문에서 온 자리표시 값이다.
     * 할인·실물책이 빈 글자면 그 줄을 뺀다. 실물책 배송 안내는 프리미엄에만 넣는다.
     */
    private static Rendered orderPaid(SystemMail kind, Map<String, String> s, Map<String, String> v, String product) {
        Slot slot = new Slot(kind, s, v);
        boolean premium = SystemMailSlots.product(product) == SystemMailSlots.PREMIUM;
        StringBuilder h = open("그림책 모험대 이용권이 열렸어요", slot.plain("preheader"));

        // 01 머리 그림. 로고, 제목, 그림책 사진, 아래 물결까지 한 장이다.
        h.append("<tr><td bgcolor=\"#ffe37a\" style=\"padding:0;background:#ffe37a;font-size:0;line-height:0\">")
                .append(img("order-paid-header", "그림책 모험대 이용권이 열렸어요!", 640, 688, "")).append("</td></tr>");

        // 02 구매 내역
        String discount = v.getOrDefault("할인", "");
        String book = v.getOrDefault("실물책", "");
        String rows = row("이용권", slot.html("pass"))
                + (book == null || book.isBlank() ? "" : row("실물 모험책", esc(book)))
                + row("주문번호", esc(v.getOrDefault("주문번호", "")))
                + row("이용 계정", "<span style=\"word-break:break-all\">" + esc(v.getOrDefault("계정", "")) + "</span>")
                + row("이용 기간", nowrap(esc(v.getOrDefault("기간", ""))))
                + row("결제 방법", slot.html("payMethod"))
                + (discount == null || discount.isBlank() ? "" : row("사전 신청 할인", esc(discount)));
        String card = "<tr><td class=\"sm-card\" style=\"padding:36px 32px\">"
                + "<div style=\"font-size:26px;line-height:36px;font-weight:800;color:" + INK + "\">" + slot.html("cardTitle") + "</div>"
                + table("style=\"margin-top:8px\"", rows)
                + "<div style=\"margin:16px 0;border-top:2px dashed #d5c5f5;height:0;line-height:0;font-size:0\">&nbsp;</div>"
                + table("", "<tr><td valign=\"middle\" style=\"font-size:20px;line-height:28px;font-weight:700;color:" + INK
                        + "\">결제 금액</td><td align=\"right\" valign=\"middle\" style=\"font-size:30px;line-height:40px;"
                        + "font-weight:800;color:" + BRAND + ";white-space:nowrap\">" + esc(v.getOrDefault("금액", "")) + "</td></tr>")
                + "</td></tr>";
        h.append("<tr><td class=\"sm-px\" style=\"padding:48px 40px 64px;text-align:center\">")
                .append("<h1 style=\"margin:0;font-size:32px;line-height:42px;font-weight:800;color:").append(INK)
                .append(";letter-spacing:-0.5px\">").append(slot.html("thanks")).append("</h1>")
                .append("<p style=\"margin:24px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append(slot.html("intro")).append("</p>")
                .append("<div style=\"height:24px;line-height:24px;font-size:0\">&nbsp;</div>")
                .append(table("bgcolor=\"" + CARD + "\" style=\"background:" + CARD + ";border-radius:32px;text-align:left\"", card))
                .append("</td></tr>");

        // 03 이번 주에 만날 그림책
        h.append("<tr><td style=\"padding:0;font-size:0;line-height:0\">").append(img("wave-sky", "", 640, 24, "")).append("</td></tr>")
                .append("<tr><td bgcolor=\"").append(SKY).append("\" class=\"sm-px\" style=\"background:").append(SKY).append(";padding:40px 40px 20px;text-align:center\">")
                .append("<h2 style=\"margin:0;font-size:32px;line-height:42px;font-weight:800;color:").append(NAVY)
                .append(";letter-spacing:-0.5px\">").append(slot.html("weekTitle")).append("</h2>")
                .append("<div style=\"height:4px;line-height:4px;font-size:0\">&nbsp;</div>")
                .append(img("order-paid-cover", slot.plain("bookTitle") + " 표지", 264, 318, "margin:0 auto"))
                .append("<div style=\"margin-top:-8px;font-size:20px;line-height:30px;font-weight:700;color:").append(NAVY).append("\">")
                .append(slot.html("bookTitle")).append("</div>")
                .append("<div style=\"height:28px;line-height:28px;font-size:0\">&nbsp;</div>")
                .append(table("bgcolor=\"#ffffff\" style=\"background:#ffffff;border:3px solid " + SKY_LINE + ";border-radius:32px;text-align:left\"",
                        "<tr><td class=\"sm-card\" style=\"padding:8px 32px\">"
                                + table("", step("1", false, "#d5c5f5", "#512fa8", INK, slot.html("day1Title"), slot.html("day1Text"))
                                        + step("2", true, SKY, NAVY, INK, slot.html("day2Title"), slot.html("day2Text"))
                                        + step("3", true, "#ffc7a0", "#632806", INK, slot.html("day3Title"), slot.html("day3Text"))
                                        + step("4", true, "#ffe37a", INK, INK, slot.html("day4Title"), slot.html("day4Text")))
                                + "</td></tr>"))
                .append("</td></tr>")
                .append("<tr><td bgcolor=\"").append(SKY).append("\" style=\"padding:28px 0 0;background:").append(SKY).append(";font-size:0;line-height:0\">")
                .append(img("prereg-village", "", 640, 274, "")).append("</td></tr>");

        // 04 이용 안내
        StringBuilder info = new StringBuilder();
        boolean first = true;
        for (String k : SystemMailSlots.orderInfoKeys(premium)) {
            info.append("<div style=\"").append(first ? "" : "margin-top:20px;").append("font-size:18px;line-height:28px;font-weight:700;color:")
                    .append(INK).append("\">").append(slot.html(k + "Title")).append("</div>")
                    .append("<div style=\"margin-top:4px;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                    .append(slot.linked(k + "Text", TEXT)).append("</div>");
            first = false;
        }
        h.append("<tr><td class=\"sm-px\" style=\"padding:56px 40px 64px\">")
                .append("<h2 style=\"margin:0;font-size:26px;line-height:36px;font-weight:800;color:").append(INK).append("\">")
                .append(slot.html("infoTitle")).append("</h2>")
                .append("<div style=\"height:16px;line-height:16px;font-size:0\">&nbsp;</div>")
                .append(table("bgcolor=\"" + LETTER + "\" style=\"background:" + LETTER + ";border-radius:32px\"",
                        "<tr><td class=\"sm-card\" style=\"padding:32px\">" + info + "</td></tr>"))
                .append("</td></tr>");

        footer(h, slot, "");
        return close(h, List.of("order-paid-header", "wave-sky", "order-paid-cover", "prereg-village", "footer-logo"));
    }

    /**
     * MAIL-04. 사전 신청 때 구매 안내 메일 받기(광고성 정보 수신)를 고른 분께 1월 4일에 보내는 광고 메일이다.
     * 티켓의 가격·할인 줄과 구성 카드의 숫자는 고른 상품에서 정한다. 상품을 안 골랐으면 두 가격을 다 쓰고 구성은 프리미엄 칸까지 보여 준다.
     * 버튼은 {링크}, 맨 아래 수신 거부 링크는 {수신거부}로 간다. 제목의 (광고)는 보낼 때 붙인다(SystemMailAdminService).
     */
    private static Rendered purchaseGuide(SystemMail kind, Map<String, String> s, Map<String, String> v, String product) {
        Slot slot = new Slot(kind, s, v);
        SystemMailSlots.Product p = SystemMailSlots.product(product);
        boolean premium = p == SystemMailSlots.PREMIUM;
        StringBuilder h = open("그림책 모험대가 오늘 출발해요", slot.plain("preheader"));
        String href = esc(v.getOrDefault("링크", ""));

        // 01 머리 그림
        h.append("<tr><td bgcolor=\"").append(ACTION).append("\" style=\"padding:0;background:").append(ACTION).append(";font-size:0;line-height:0\">")
                .append(img("purchase-guide-header", "그림책 모험대가 오늘 출발해요!", 640, 688, "")).append("</td></tr>");

        // 02 할인 티켓
        String head;
        String discountLine;
        if (p == null) {
            head = "<div style=\"font-size:28px;line-height:40px;font-weight:800;color:#ffffff\">사전 신청자 구매가</div>"
                    + "<div style=\"margin-top:4px;font-size:30px;line-height:44px;font-weight:800;color:" + GOLD + "\">"
                    + nowrap("기본형 " + SystemMailSlots.BASIC.sale()) + "<br>" + nowrap("프리미엄 " + SystemMailSlots.PREMIUM.sale()) + "</div>";
            discountLine = "일반 구매가에서 기본형 " + SystemMailSlots.BASIC.discount() + ", 프리미엄 " + SystemMailSlots.PREMIUM.discount() + " 할인";
        } else {
            head = "<div style=\"font-size:28px;line-height:40px;font-weight:800;color:#ffffff\">" + p.guideName() + "</div>"
                    + "<div style=\"font-size:44px;line-height:56px;font-weight:800;color:" + GOLD + "\">" + p.sale() + "</div>";
            discountLine = "일반 구매가 " + p.list() + "에서 " + p.discount() + " 할인";
        }
        // 시안(할인 티켓 560x428): 위 칸(머리 글, 눈송이) + 절취선 띠(양쪽 홈) + 아래 칸(할인 글, 버튼, 안내, 눈송이).
        // 눈송이 좌표는 시안 그대로라 옆 칸(20%) 안쪽 여백으로 맞춘다.
        String top = "<tr><td bgcolor=\"" + ACTION + "\" style=\"background:" + ACTION + ";border-radius:32px 32px 0 0;padding:0\">"
                + table("", "<tr>"
                        + "<td width=\"20%\" valign=\"top\" style=\"width:20%;padding:30px 0 0 34px;font-size:0;line-height:0\">"
                        + flake(36) + "<div style=\"height:18px;line-height:18px;font-size:0\">&nbsp;</div>"
                        + "<div class=\"sm-hide\" style=\"padding-left:44px\">" + flake(20) + "</div></td>"
                        + "<td width=\"60%\" align=\"center\" valign=\"top\" style=\"width:60%;padding:36px 0 16px;text-align:center\">" + head + "</td>"
                        + "<td width=\"20%\" valign=\"top\" style=\"width:20%;padding:36px 0 0 30px;font-size:0;line-height:0\">" + flake(30) + "</td>"
                        + "</tr>")
                + "</td></tr>";
        String notch = "<tr><td style=\"padding:0;font-size:0;line-height:0\">" + img("guide-ticket-notch", "", 560, 32, "") + "</td></tr>";
        String bottom = "<tr><td bgcolor=\"" + ACTION + "\" style=\"background:" + ACTION + ";border-radius:0 0 32px 32px;padding:0\">"
                + table("", "<tr><td class=\"sm-card\" align=\"center\" style=\"padding:12px 40px 0;text-align:center\">"
                        + "<div style=\"font-size:18px;line-height:28px;color:#ffffff\">" + esc(discountLine) + "<br>"
                        + slot.html("period").replace("  ", "&nbsp;&nbsp;") + "</div>"
                        + "<div style=\"height:28px;line-height:28px;font-size:0\">&nbsp;</div>"
                        + pill(href, slot.html("button"), "#ffffff", BRAND, true)
                        + "</td></tr>")
                + table("", "<tr>"
                        + "<td width=\"20%\" valign=\"top\" style=\"width:20%;padding:24px 0 0 40px;font-size:0;line-height:0\">" + flake(24) + "</td>"
                        + "<td width=\"60%\" align=\"center\" valign=\"top\" style=\"width:60%;padding:28px 0 36px;text-align:center;"
                        + "font-size:16px;line-height:24px;color:#d5c5f5\">" + slot.html("ticketNote") + "</td>"
                        + "<td width=\"20%\" valign=\"top\" style=\"width:20%;padding:24px 0 28px 40px;font-size:0;line-height:0\">" + flake(36) + "</td>"
                        + "</tr>")
                + "</td></tr>";
        String ticket = top + notch + bottom;
        h.append("<tr><td class=\"sm-px\" style=\"padding:48px 40px 64px;text-align:center\">")
                .append("<h1 style=\"margin:0;font-size:32px;line-height:42px;font-weight:800;color:").append(INK)
                .append(";letter-spacing:-0.5px\">").append(slot.html("thanks")).append("</h1>")
                .append("<p style=\"margin:24px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append(slot.html("intro")).append("</p>")
                .append("<div style=\"height:24px;line-height:24px;font-size:0\">&nbsp;</div>")
                .append(table("style=\"max-width:560px;margin:0 auto\"", ticket))
                .append("</td></tr>");

        // 03 구매 방법
        String arrow = "<tr><td align=\"center\" style=\"padding:8px 0;font-size:0;line-height:0\">"
                + "<img src=\"cid:system-icon-arrow-down\" alt=\"\" width=\"24\" height=\"24\" style=\"display:block;margin:0 auto;border:0\"></td></tr>";
        String steps = guideStep("1", "#d5c5f5", "#40278a", slot.html("step1Title"), slot.html("step1Text"))
                + arrow + guideStep("2", "#baa0ec", "#40278a", slot.html("step2Title"),
                        slot.html(premium ? "step2TextPremium" : "step2Text"))
                + arrow + guideStep("3", ACTION, "#ffffff", slot.html("step3Title"), slot.html("step3Text"))
                + arrow + guideStep(null, "#ffe37a", INK, slot.html("doneTitle"), slot.html("doneText"));
        h.append("<tr><td style=\"padding:0;font-size:0;line-height:0\">").append(img("wave-sky", "", 640, 24, "")).append("</td></tr>")
                .append("<tr><td bgcolor=\"").append(SKY).append("\" class=\"sm-px\" style=\"background:").append(SKY).append(";padding:40px 40px 28px;text-align:center\">")
                .append("<h2 style=\"margin:0;font-size:32px;line-height:42px;font-weight:800;color:").append(NAVY)
                .append(";letter-spacing:-0.5px\">").append(slot.html("stepsTitle")).append("</h2>")
                .append("<div style=\"height:28px;line-height:28px;font-size:0\">&nbsp;</div>")
                .append(table("style=\"text-align:left\"", steps))
                .append("</td></tr>")
                .append("<tr><td bgcolor=\"").append(SKY).append("\" style=\"padding:0;background:").append(SKY).append(";font-size:0;line-height:0\">")
                .append(img("purchase-guide-village", "", 640, 164, "")).append("</td></tr>");

        // 04 이용권 구성
        String title = p == null ? "모험대 이용권" : p.guideName();
        String tiles = tileRow(tile("새 그림책", "4편", "#ffffff", INK, BRAND), tile("모험 1·2·3 활동", "12회", "#ffffff", INK, BRAND))
                + spacer(12)
                + tileRow(tile("독서 리포트", "매주", "#ffffff", INK, BRAND), tile("그림책 모험록", "1권", "#ffffff", INK, BRAND));
        StringBuilder makeup = new StringBuilder()
                .append("<div style=\"font-size:30px;line-height:40px;font-weight:800;color:").append(INK).append(";text-align:center\">").append(title).append("</div>")
                .append("<div style=\"height:12px;line-height:12px;font-size:0\">&nbsp;</div>")
                .append(table("", tiles));
        if (p == SystemMailSlots.BASIC) {
            makeup.append("<div style=\"margin-top:12px;font-size:18px;line-height:28px;color:").append(TEXT).append(";text-align:center\">")
                    .append(slot.html("basicNote")).append("</div>");
        } else {
            makeup.append("<div style=\"margin-top:20px;font-size:20px;line-height:30px;font-weight:700;color:").append(BRAND).append(";text-align:center\">")
                    .append(slot.html("premiumTitle")).append(p == null ? " (프리미엄)" : "").append("</div>")
                    .append("<div style=\"height:12px;line-height:12px;font-size:0\">&nbsp;</div>")
                    .append(table("", tileRow(tile("맞춤 PDF", "1개", ACTION, "#ffffff", "#ffe37a"),
                            tile("실물 모험책", "1권", ACTION, "#ffffff", "#ffe37a"))))
                    .append("<div style=\"margin-top:12px;font-size:18px;line-height:28px;color:").append(TEXT).append(";text-align:center\">")
                    .append(slot.html("premiumNote")).append("</div>");
        }
        h.append("<tr><td class=\"sm-px\" style=\"padding:56px 40px 64px;text-align:center\">")
                .append(table("bgcolor=\"" + SKY + "\" style=\"background:" + SKY + ";border-radius:32px;text-align:left\"",
                        "<tr><td style=\"padding:32px 24px 28px\">" + makeup + "</td></tr>"))
                .append("<div style=\"height:24px;line-height:24px;font-size:0\">&nbsp;</div>")
                .append(pill(href, slot.html("button") + " →", ACTION, "#ffffff", false))
                .append("<p style=\"margin:24px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append(slot.linked("closing", TEXT)).append("</p>")
                .append("</td></tr>");

        String unsubscribe = "<div style=\"margin-top:12px;font-size:14px;line-height:22px\"><a href=\""
                + esc(v.getOrDefault("수신거부", "")) + "\" target=\"_blank\" style=\"color:#ffffff;font-weight:700;text-decoration:underline\">"
                + slot.html("unsubscribe") + "</a></div>";
        footer(h, slot, unsubscribe);
        return close(h, List.of("purchase-guide-header", "guide-flake-36", "guide-flake-30", "guide-flake-24", "guide-flake-20",
                "guide-ticket-notch", "icon-arrow", "wave-sky", "icon-arrow-down", "icon-check", "purchase-guide-village", "footer-logo"));
    }

    /** 보라 띠 푸터. 로고, 맺음말 칸, 덧붙일 HTML(수신 거부 링크 등). */
    private static void footer(StringBuilder h, Slot slot, String extra) {
        h.append("<tr><td align=\"center\" bgcolor=\"").append(ACTION).append("\" style=\"background:").append(ACTION)
                .append(";padding:40px;text-align:center\">")
                .append(img("footer-logo", "Q-Story", 140, 50, "margin:0 auto"))
                .append("<div style=\"margin-top:12px;font-size:14px;line-height:21px;color:#ffffff\">")
                .append(slot.linked("footer", "#ffffff")).append("</div>")
                .append(extra)
                .append("</td></tr>");
    }

    /** 64px 높이 알약 버튼. arrow면 글자 뒤에 보라 화살표 그림을 붙인다(흰 버튼용). */
    private static String pill(String href, String label, String bg, String fg, boolean arrow) {
        String icon = arrow ? "&nbsp;&nbsp;<img src=\"cid:system-icon-arrow\" alt=\"\" width=\"24\" height=\"24\" "
                + "style=\"display:inline-block;vertical-align:-5px;border:0\">" : "";
        return table("", "<tr><td align=\"center\" bgcolor=\"" + bg + "\" style=\"background:" + bg + ";border-radius:999px\">"
                + "<a href=\"" + href + "\" target=\"_blank\" style=\"display:block;padding:17px 24px;font-size:20px;line-height:30px;"
                + "font-weight:700;color:" + fg + ";text-decoration:none;border-radius:999px;font-family:" + FONT + "\">"
                + label + icon + "</a></td></tr>");
    }

    /** MAIL-04 구매 방법 카드 하나. n이 null이면 STEP 대신 체크 그림을 넣는다(마지막 칸). */
    private static String guideStep(String n, String bg, String fg, String title, String sub) {
        String mark = n == null
                ? "<img src=\"cid:system-icon-check\" alt=\"\" width=\"44\" height=\"44\" style=\"display:block;margin:0 auto;border:0\">"
                : "<div style=\"font-size:14px;line-height:16px;font-weight:800;color:" + fg + "\">STEP</div>"
                        + "<div style=\"margin-top:2px;font-size:34px;line-height:36px;font-weight:800;color:" + fg + "\">" + n + "</div>";
        // 시안은 카드 테두리를 왼쪽 STEP 칸 색과 맞추고, 마지막 칸(체크)은 카드 전체가 노랑이다.
        String card = n == null ? bg : "#ffffff";
        return "<tr><td>" + table("bgcolor=\"" + card + "\" style=\"background:" + card + ";border:3px solid " + bg + ";border-radius:24px\"",
                "<tr><td width=\"104\" align=\"center\" valign=\"middle\" bgcolor=\"" + bg + "\" style=\"width:104px;background:" + bg
                        + ";border-radius:21px 0 0 21px;padding:24px 0;text-align:center\">" + mark + "</td>"
                        + "<td valign=\"middle\" style=\"padding:24px\"><div style=\"font-size:22px;line-height:30px;font-weight:800;color:" + INK
                        + "\">" + title + "</div><div style=\"margin-top:6px;font-size:18px;line-height:28px;color:" + TEXT + "\">" + sub
                        + "</div></td></tr>") + "</td></tr>";
    }

    /** 구성 칸 두 개를 한 줄에. 가운데 12px 띄운다. */
    private static String tileRow(String left, String right) {
        return "<tr><td width=\"50%\" valign=\"top\" style=\"padding-right:6px\">" + left + "</td>"
                + "<td width=\"50%\" valign=\"top\" style=\"padding-left:6px\">" + right + "</td></tr>";
    }

    private static String tile(String label, String value, String bg, String labelColor, String valueColor) {
        return table("bgcolor=\"" + bg + "\" style=\"background:" + bg + ";border-radius:24px\"",
                "<tr><td style=\"padding:20px 16px 20px 22px\"><div style=\"font-size:18px;line-height:28px;font-weight:700;color:" + labelColor
                        + "\">" + label + "</div><div style=\"margin-top:4px;font-size:34px;line-height:44px;font-weight:800;color:" + valueColor
                        + "\">" + value + "</div></td></tr>");
    }

    private static String spacer(int px) {
        return "<tr><td colspan=\"2\" style=\"height:" + px + "px;line-height:" + px + "px;font-size:0\">&nbsp;</td></tr>";
    }

    private static String nowrap(String html) {
        return "<span style=\"white-space:nowrap\">" + html + "</span>";
    }

    /**
     * 관리자 화면 미리보기용. cid 그림을 data: 주소로 바꿔 iframe에서 바로 보이게 한다. 메일로 보내는 HTML에는 쓰지 않는다.
     */
    public static String preview(Rendered r) {
        String html = r.html();
        for (Map.Entry<String, AdminMailSender.Image> e : r.inline().entrySet()) {
            String data = "data:" + e.getValue().contentType() + ";base64,"
                    + java.util.Base64.getEncoder().encodeToString(e.getValue().bytes());
            html = html.replace("cid:" + e.getKey() + "\"", data + "\"");
        }
        return html;
    }

    /** 칸 글 하나를 꺼내 자리표시를 채운다. html은 이스케이프하고 줄바꿈을 br로, linked는 도움 메일 주소를 링크로 만든다. */
    private record Slot(SystemMail kind, Map<String, String> slots, Map<String, String> values) {
        String plain(String name) {
            return SystemMailSlots.oneLine(kind.fillMarks(slots.getOrDefault(name, ""), values));
        }

        String html(String name) {
            return esc(kind.fillMarks(slots.getOrDefault(name, ""), values)).replace("\n", "<br>");
        }

        String linked(String name, String color) {
            return html(name).replace(HELP_MAIL, mailLink(color));
        }
    }

    private static StringBuilder open(String title, String preheader) {
        StringBuilder h = new StringBuilder(12_000);
        h.append("<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<meta name=\"color-scheme\" content=\"light\">")
                .append("<style>@media (max-width:480px){.sm-px{padding-left:20px!important;padding-right:20px!important}"
                        + ".sm-card{padding-left:20px!important;padding-right:20px!important}.sm-hide{display:none!important}}</style><title>").append(esc(title)).append("</title></head>")
                .append("<body style=\"margin:0;padding:0;background:#f3f1fa;-webkit-text-size-adjust:100%\">")
                .append("<div style=\"display:none;max-height:0;overflow:hidden;opacity:0\">").append(esc(preheader)).append("</div>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#f3f1fa\">")
                .append("<tr><td align=\"center\" style=\"padding:24px 0\">")
                .append("<table role=\"presentation\" width=\"640\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#ffffff\"")
                .append(" style=\"width:100%;max-width:640px;background:#ffffff;word-break:keep-all;font-family:").append(FONT).append("\">");
        return h;
    }

    private static Rendered close(StringBuilder h, List<String> ids) {
        h.append("</table></td></tr></table></body></html>");
        Map<String, AdminMailSender.Image> all = images();
        Map<String, AdminMailSender.Image> inline = new LinkedHashMap<>();
        for (String id : ids) inline.put("system-" + id, all.get(id));
        return new Rendered(h.toString(), inline);
    }

    private static String row(String label, String value) {
        return "<tr><td width=\"40%\" valign=\"top\" style=\"padding:8px 12px 8px 0;font-size:18px;line-height:28px;color:" + TEXT
                + "\">" + label + "</td><td align=\"right\" valign=\"top\" style=\"padding:8px 0;font-size:18px;"
                + "line-height:28px;font-weight:700;color:" + INK + ";text-align:right;word-break:keep-all\">" + value + "</td></tr>";
    }

    /** 순서 한 줄. 둘째 줄부터 위에 옅은 선을 긋는다. titleColor는 제목 글자색(사전신청 완료 메일 1번은 빨강). */
    private static String step(String n, boolean line, String bg, String fg, String titleColor, String title, String sub) {
        String border = line ? "border-top:1px solid " + LINE + ";" : "";
        return "<tr><td width=\"64\" valign=\"middle\" style=\"" + border + "padding:24px 20px 24px 0\">"
                + "<div style=\"width:64px;height:64px;border-radius:32px;background:" + bg + ";text-align:center;font-size:28px;"
                + "line-height:64px;font-weight:800;color:" + fg + "\">" + n + "</div></td>"
                + "<td valign=\"middle\" style=\"" + border + "padding:24px 0\"><div style=\"font-size:20px;line-height:30px;font-weight:700;color:" + titleColor
                + "\">" + title + "</div><div style=\"margin-top:4px;font-size:18px;line-height:28px;color:" + TEXT + "\">" + sub
                + "</div></td></tr>";
    }

    private static String mailLink(String color) {
        return "<a href=\"mailto:" + HELP_MAIL + "\" style=\"color:" + color + ";text-decoration:none\">" + HELP_MAIL + "</a>";
    }

    /** 할인 티켓 눈송이(시안 크기 그대로, 늘이지 않는다). */
    private static String flake(int size) {
        return "<img src=\"cid:system-guide-flake-" + size + "\" alt=\"\" width=\"" + size + "\" height=\"" + size + "\""
                + " style=\"display:block;width:" + size + "px;height:" + size + "px;border:0\">";
    }

    private static String img(String id, String alt, int width, int height, String extra) {
        return "<img src=\"cid:system-" + id + "\" alt=\"" + esc(alt) + "\" width=\"" + width + "\" height=\"" + height + "\""
                + " style=\"display:block;width:100%;max-width:" + width + "px;height:auto;border:0;outline:none;text-decoration:none;"
                + extra + "\">";
    }

    private static String table(String attrs, String inner) {
        return "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" " + attrs + ">"
                + inner + "</table>";
    }

    private static String esc(String s) {
        return AdminMailRenderer.escape(s == null ? "" : s);
    }

    static Map<String, AdminMailSender.Image> images() {
        Map<String, AdminMailSender.Image> m = loaded;
        if (m != null) return m;
        synchronized (SystemMailHtml.class) {
            if (loaded == null) {
                Map<String, AdminMailSender.Image> read = new LinkedHashMap<>();
                FILES.forEach((id, file) -> read.put(id, read(file)));
                loaded = Map.copyOf(read);
            }
            return loaded;
        }
    }

    private static AdminMailSender.Image read(String file) {
        try (InputStream in = SystemMailHtml.class.getResourceAsStream("/mail/system/" + file)) {
            if (in == null) throw new IllegalStateException("missing mail image " + file);
            return new AdminMailSender.Image(in.readAllBytes(), file.endsWith(".png") ? "image/png" : "image/jpeg");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
