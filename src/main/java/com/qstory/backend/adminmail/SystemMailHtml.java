package com.qstory.backend.adminmail;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 자동 메일의 HTML 본문. 피그마 '웰컴 메일' 페이지의 MAIL-06A(3378:223, 가입 인증번호), MAIL-06B(3378:257, 사전 신청 인증번호),
 * MAIL-03(3168:7167, 사전 신청 완료)을 메일용 표로 옮겼다.
 *
 * <p>관리자 화면에서 고치는 문구(SystemMailTemplates)는 제목과 글자 본문에만 쓰인다. HTML은 시안 문구에 값만 채운다.
 * 받는 쪽이 HTML을 못 보면 글자 본문이 나온다.
 *
 * <p>그림은 src/main/resources/mail/system에 있고 cid:system-{이름}으로 붙는다. 메일마다 실제로 쓴 그림만 붙인다.
 */
public final class SystemMailHtml {

    /** HTML 본문과 거기에 붙일 그림(cid 이름 → 파일). */
    public record Rendered(String html, Map<String, AdminMailSender.Image> inline) {}

    /** 인증번호 메일 두 가지. 제목 두 줄과 안내 한 줄만 다르다. */
    public enum CodeKind {
        SIGNUP("Q-Story 회원가입", "회원가입 화면에 아래 번호를 입력해 주세요."),
        WINTER_PREREG("그림책 모험대 사전 신청", "사전 신청 화면에 아래 번호를 입력해 주세요.");

        final String titleTop;
        final String guide;

        CodeKind(String titleTop, String guide) {
            this.titleTop = titleTop;
            this.guide = guide;
        }
    }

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
    static final String HELP_MAIL = "qstoryai@gmail.com";

    private static final Map<String, String> FILES = Map.of(
            "logo", "logo.png", "prereg-header", "prereg-header.jpg", "wave-sky", "wave-sky.png",
            "prereg-village", "prereg-village.jpg", "footer-logo", "footer-logo.png");
    private static volatile Map<String, AdminMailSender.Image> loaded;

    private SystemMailHtml() {}

    /** MAIL-06A·06B. 인증번호와 유효 시간(분)을 채운다. */
    public static Rendered code(CodeKind kind, String code, long validMinutes) {
        String safeCode = esc(code);
        StringBuilder h = open(kind.titleTop + " 인증번호", "인증번호 " + code + " · " + validMinutes + "분 안에 입력해 주세요.");
        h.append("<tr><td class=\"sm-px\" style=\"padding:44px 48px 40px\">")
                .append(img("logo", "Q-Story", 144, 53, "margin:0"))
                .append("<div style=\"height:40px;line-height:40px;font-size:0\">&nbsp;</div>")
                .append("<h1 style=\"margin:0;font-size:34px;line-height:46px;font-weight:700;color:").append(INK)
                .append(";letter-spacing:-0.5px\">").append(esc(kind.titleTop)).append("<br>인증번호예요</h1>")
                .append("<p style=\"margin:12px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append(esc(kind.guide)).append("</p>")
                .append("<div style=\"height:40px;line-height:40px;font-size:0\">&nbsp;</div>")
                .append(table("", "<tr><td align=\"center\" bgcolor=\"" + CODE_BG + "\" style=\"background:" + CODE_BG
                        + ";border-radius:24px;padding:36px 16px 32px;text-align:center\">"
                        + "<div style=\"font-size:64px;line-height:76px;font-weight:700;color:" + BRAND
                        + ";letter-spacing:6px;font-family:" + FONT + "\">" + safeCode + "</div>"
                        + "<div style=\"margin-top:8px;font-size:16px;line-height:24px;font-weight:500;color:" + NAVY + "\">"
                        + validMinutes + "분 안에 입력해 주세요</div></td></tr>"))
                .append("<div style=\"height:40px;line-height:40px;font-size:0\">&nbsp;</div>")
                .append("<p style=\"margin:0;font-size:16px;line-height:26px;color:").append(TEXT).append("\">")
                .append("직접 요청하지 않으셨다면 이 메일은 무시해 주세요.<br>인증번호는 다른 사람에게 알려 주지 마세요.</p>")
                .append("<div style=\"height:40px;line-height:40px;font-size:0\">&nbsp;</div>")
                .append("<div style=\"border-top:1px solid ").append(LINE).append(";padding-top:24px;font-size:14px;line-height:22px;color:")
                .append(MUTED).append("\">Q-Story &nbsp;·&nbsp; 궁금한 점은 ").append(mailLink(MUTED))
                .append("으로 물어봐 주세요.</div>")
                .append("</td></tr>");
        return close(h, List.of("logo"));
    }

    /**
     * MAIL-03. 신청 이메일, 고른 상품(BASIC·PREMIUM, 그 밖은 둘 다 보여 준다), 구매 안내 메일 수신 여부, 신청 내역 주소를 채운다.
     * 시안의 가격 줄(16,900원, 실물책 미포함)은 예전 값이라 쓰지 않는다.
     */
    public static Rendered preregConfirmed(String email, String product, boolean purchaseMailOptIn, String link) {
        StringBuilder h = open("그림책 모험대 사전 신청 완료", "할인 신청이 잘 접수됐어요. 지금은 결제할 것이 없어요.");
        String href = esc(link);

        // 01 머리 그림. 로고, 제목, 큐돌이 사진, 아래 물결까지 한 장이다.
        h.append("<tr><td bgcolor=\"").append(SKY).append("\" style=\"padding:0;background:").append(SKY).append(";font-size:0;line-height:0\">")
                .append(img("prereg-header", "그림책 모험대 사전 신청 완료!", 640, 688, "")).append("</td></tr>");

        // 02 신청 내역
        String price = switch (product == null ? "" : product) {
            case "BASIC" -> priceLine("기본형", "19,900원", "24,900원");
            case "PREMIUM" -> priceLine("프리미엄", "49,900원", "59,900원");
            default -> priceLine("기본형", "19,900원", "24,900원") + "<br>" + priceLine("프리미엄", "49,900원", "59,900원");
        };
        String card = "<tr><td class=\"sm-card\" style=\"padding:36px 32px\">"
                + "<div style=\"font-size:26px;line-height:36px;font-weight:700;color:" + INK + "\">신청 내역</div>"
                + table("style=\"margin-top:12px\"",
                        row("신청 이메일", "<span style=\"word-break:break-all\">" + esc(email) + "</span>")
                                + row("이용권", "그림책 모험대 1기 · 4주")
                                + row("사전 신청 할인가", price)
                                + row("1월 4일 구매 안내 메일", purchaseMailOptIn ? "받기" : "받지 않기"))
                + "<div style=\"margin:16px 0;border-top:2px dashed #d5c5f5;height:0;line-height:0;font-size:0\">&nbsp;</div>"
                + table("", "<tr><td valign=\"middle\" style=\"font-size:20px;line-height:28px;font-weight:700;color:" + INK
                        + "\">오늘 결제한 금액</td><td align=\"right\" valign=\"middle\" style=\"font-size:30px;line-height:40px;"
                        + "font-weight:800;color:" + BRAND + ";white-space:nowrap\">0원</td></tr>")
                + "</td></tr>";
        h.append("<tr><td class=\"sm-px\" style=\"padding:48px 40px 64px;text-align:center\">")
                .append("<h1 style=\"margin:0;font-size:32px;line-height:42px;font-weight:800;color:").append(INK)
                .append(";letter-spacing:-0.5px\">보호자님, 신청해 주셔서 고마워요</h1>")
                .append("<p style=\"margin:24px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append("할인 신청이 잘 접수됐어요.<br>지금은 결제할 것이 없고, 자동으로 결제되지도 않아요.</p>")
                .append("<div style=\"height:24px;line-height:24px;font-size:0\">&nbsp;</div>")
                .append(table("bgcolor=\"" + LETTER + "\" style=\"background:" + LETTER + ";border-radius:32px;text-align:left\"", card))
                .append("</td></tr>");

        // 03 구매 안내
        h.append("<tr><td style=\"padding:0;font-size:0;line-height:0\">").append(img("wave-sky", "", 640, 24, "")).append("</td></tr>")
                .append("<tr><td bgcolor=\"").append(SKY).append("\" class=\"sm-px\" style=\"background:").append(SKY).append(";padding:40px 40px 28px;text-align:center\">")
                .append("<h2 style=\"margin:0;font-size:32px;line-height:42px;font-weight:800;color:").append(NAVY)
                .append(";letter-spacing:-0.5px\">1월 4일에<br>다시 만나요!</h2>")
                .append("<div style=\"height:28px;line-height:28px;font-size:0\">&nbsp;</div>")
                .append(table("bgcolor=\"#ffffff\" style=\"background:#ffffff;border:3px solid " + SKY_LINE + ";border-radius:32px;text-align:left\"",
                        "<tr><td class=\"sm-card\" style=\"padding:12px 32px\">"
                                + table("", step("1", false, "#d5c5f5", "#512fa8", "1월 4일 월요일, 메일을 보내 드려요.", "할인가로 살 수 있는 구매 안내 메일이에요.")
                                        + step("2", true, SKY, NAVY, "신청한 이메일로 로그인해요.", "다른 계정에서는 할인이 적용되지 않아요.")
                                        + step("3", true, "#ffc7a0", "#632806", "주문하고 계좌로 이체해요.", "입금을 확인하면 이용권을 열어 드려요."))
                                + "</td></tr>"))
                .append("<p style=\"margin:28px 0 0;font-size:18px;line-height:28px;color:").append(NAVY).append("\">")
                .append("1월 4일에 구매하면 그날 바로,<br>5일~11일에 구매하면 1월 11일에 첫 모험을 시작해요.</p>")
                .append("</td></tr>")
                .append("<tr><td bgcolor=\"").append(SKY).append("\" style=\"padding:0;background:").append(SKY).append(";font-size:0;line-height:0\">")
                .append(img("prereg-village", "", 640, 274, "")).append("</td></tr>");

        // 04 도움말
        String linkStyle = "color:" + BRAND + ";font-weight:700;text-decoration:underline";
        h.append("<tr><td class=\"sm-px\" style=\"padding:32px 40px 56px\">")
                .append("<h2 style=\"margin:0;font-size:26px;line-height:36px;font-weight:700;color:").append(INK).append("\">신청을 바꾸고 싶다면</h2>")
                .append("<p style=\"margin:16px 0 0;font-size:18px;line-height:28px;color:").append(TEXT).append("\">")
                .append("구매 안내 메일을 받지 않거나 사전 신청을 취소할 수 있어요.<br>궁금한 점은 ").append(mailLink(TEXT))
                .append("으로 물어봐 주세요.</p>")
                .append("<p style=\"margin:16px 0 0;font-size:18px;line-height:28px\">")
                .append("<a href=\"").append(href).append("\" target=\"_blank\" style=\"").append(linkStyle).append("\">안내 메일 설정 바꾸기</a>")
                .append("&nbsp;&nbsp;&nbsp;&nbsp;&nbsp;")
                .append("<a href=\"").append(href).append("\" target=\"_blank\" style=\"").append(linkStyle).append("\">사전 신청 취소</a></p>")
                .append("</td></tr>");

        // 푸터
        h.append("<tr><td align=\"center\" bgcolor=\"").append(ACTION).append("\" style=\"background:").append(ACTION)
                .append(";padding:40px;text-align:center\">")
                .append(img("footer-logo", "Q-Story", 140, 50, "margin:0 auto"))
                .append("<div style=\"margin-top:12px;font-size:14px;line-height:21px;color:#ffffff\">")
                .append("Q-Story · 그림책 모험대를 사전 신청하신 보호자님께 보내드려요.</div>")
                .append("</td></tr>");
        return close(h, List.of("prereg-header", "wave-sky", "prereg-village", "footer-logo"));
    }

    private static StringBuilder open(String title, String preheader) {
        StringBuilder h = new StringBuilder(12_000);
        h.append("<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<meta name=\"color-scheme\" content=\"light\">")
                .append("<style>@media (max-width:480px){.sm-px{padding-left:20px!important;padding-right:20px!important}"
                        + ".sm-card{padding-left:20px!important;padding-right:20px!important}}</style><title>").append(esc(title)).append("</title></head>")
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

    private static String priceLine(String name, String sale, String list) {
        return "<span style=\"white-space:nowrap\">" + name + " " + sale + "</span> <span style=\"white-space:nowrap;font-weight:400;color:"
                + TEXT + "\">(정가 " + list + ")</span>";
    }

    private static String row(String label, String value) {
        return "<tr><td width=\"40%\" valign=\"top\" style=\"padding:8px 12px 8px 0;font-size:18px;line-height:28px;color:" + TEXT
                + "\">" + label + "</td><td align=\"right\" valign=\"top\" style=\"padding:8px 0;font-size:18px;"
                + "line-height:28px;font-weight:700;color:" + INK + ";text-align:right;word-break:keep-all\">" + value + "</td></tr>";
    }

    /** 구매 순서 한 줄. 둘째 줄부터 위에 옅은 선을 긋는다. */
    private static String step(String n, boolean line, String bg, String fg, String title, String sub) {
        String border = line ? "border-top:1px solid " + LINE + ";" : "";
        return "<tr><td width=\"64\" valign=\"middle\" style=\"" + border + "padding:24px 20px 24px 0\">"
                + "<div style=\"width:64px;height:64px;border-radius:32px;background:" + bg + ";text-align:center;font-size:28px;"
                + "line-height:64px;font-weight:800;color:" + fg + "\">" + n + "</div></td>"
                + "<td valign=\"middle\" style=\"" + border + "padding:24px 0\"><div style=\"font-size:20px;line-height:30px;font-weight:700;color:" + INK
                + "\">" + title + "</div><div style=\"margin-top:4px;font-size:18px;line-height:28px;color:" + TEXT + "\">" + sub
                + "</div></td></tr>";
    }

    private static String mailLink(String color) {
        return "<a href=\"mailto:" + HELP_MAIL + "\" style=\"color:" + color + ";text-decoration:none\">" + HELP_MAIL + "</a>";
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
