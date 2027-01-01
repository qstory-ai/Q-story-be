package com.qstory.backend.adminmail;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 관리자 화면에서 쓴 제목·본문을 실제 메일 한 통(제목, 글자 본문, HTML 본문)으로 바꾼다. 외부 상태 없이 입력만으로 결과가 정해진다.
 *
 * <p>본문은 운영자가 쓴 그대로의 글이다. HTML로 해석하지 않고 모두 이스케이프한 뒤 줄바꿈만 살리고 http(s) 주소는 링크로 바꾼다.
 * {이름}은 받는 사람 이름으로 바꾼다. [사진:키 옵션]은 그 자리에 올린 사진을 넣는다(MailHtml.layout). 마케팅 수신 동의자에게 보내는 메일(MARKETING, MARKETING_NOT_PREREG)과 사전신청 구매 안내(WINTER_PREREG_PURCHASE)는 정보통신망법에 맞춰 제목 앞에 (광고)를 붙이고
 * 아래에 수신 동의 사실, 수신 거부 방법, 보낸 곳을 적는다.
 */
public final class AdminMailRenderer {

    public static final String NAME_TOKEN = "{이름}";
    public static final String IMAGE_CID = "main-image";
    static final String AD_PREFIX = "(광고) ";
    static final String SENDER_LINE = "큐스토리 | qstoryai@gmail.com";
    static final String MARKETING_FOOTER =
            "이 메일은 큐스토리 새 동화·이벤트 소식 받기(광고성 정보 수신)에 동의하신 분께 보내드렸어요.\n"
                    + "더 받고 싶지 않으시면 수신 거부 링크를 누르거나 큐스토리 마이페이지 > 알림 설정에서 마케팅 알림을 꺼 주세요.";
    static final String SERVICE_FOOTER = "이 메일은 큐스토리 회원께 보내드리는 서비스 안내 메일이에요.";
    static final String WINTER_PREREG_FOOTER =
            "이 메일은 겨울방학 그림책 모험대 사전 신청 때 구매 안내 받기(광고성 정보 수신)를 고르신 분께 보내드렸어요.\n"
                    + "더 받고 싶지 않으시면 수신 거부 링크를 누르거나 qstoryai@gmail.com으로 알려 주세요. 사전 신청과 할인은 그대로예요.";

    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"']+");

    public record Rendered(String subject, String text, String html) {}

    private AdminMailRenderer() {}

    public static Rendered render(MailAudience audience, String subject, String body, String name, boolean withImage) {
        return render(audience, subject, body, name, withImage, null);
    }

    /** unsubscribeUrl이 있으면 광고 메일 꼬리말에 "수신 거부: 주소" 줄을 붙인다(받는 사람마다 다른 서명 링크). */
    public static Rendered render(MailAudience audience, String subject, String body, String name, boolean withImage,
            String unsubscribeUrl) {
        String who = name == null || name.isBlank() ? "회원" : name.trim();
        String finalSubject = subject.trim().replace(NAME_TOKEN, who);
        if (isAd(audience) && !finalSubject.startsWith("(광고)")) finalSubject = AD_PREFIX + finalSubject;
        String finalBody = body.replace("\r\n", "\n").replace(NAME_TOKEN, who).strip();
        String optOut = isAd(audience) && unsubscribeUrl != null && !unsubscribeUrl.isBlank()
                ? "\n수신 거부: " + unsubscribeUrl.trim() : "";
        String footer = footer(audience) + optOut + "\n" + SENDER_LINE;
        String text = MailHtml.withoutPhotos(finalBody) + "\n\n----\n" + footer + "\n";
        StringBuilder html = new StringBuilder()
                .append("<!doctype html><html><body style=\"margin:0;padding:0;background:#f6f4ef\">")
                .append("<div style=\"max-width:560px;margin:0 auto;padding:24px 20px;background:#ffffff;")
                .append("font-family:'Apple SD Gothic Neo','Malgun Gothic',sans-serif;font-size:15px;line-height:1.7;color:#222\">");
        if (withImage) {
            html.append("<img src=\"cid:").append(IMAGE_CID)
                    .append("\" alt=\"\" style=\"display:block;max-width:100%;height:auto;margin:0 0 20px;border-radius:8px\">");
        }
        html.append("<div>").append(paragraphs(finalBody)).append("</div>")
                .append("<hr style=\"border:none;border-top:1px solid #e5e1d8;margin:28px 0 14px\">")
                .append("<div style=\"font-size:12px;line-height:1.6;color:#888\">").append(lines(footer)).append("</div>")
                .append("</div></body></html>");
        return new Rendered(finalSubject, text, html.toString());
    }

    /** 광고 메일인지. 사전신청 구매 안내도 신청 폼에서 (광고) 수신 동의로 받았으므로 광고로 보낸다. */
    static boolean isAd(MailAudience audience) {
        return audience == MailAudience.MARKETING || audience == MailAudience.MARKETING_NOT_PREREG
                || audience == MailAudience.WINTER_PREREG_PURCHASE;
    }

    private static String footer(MailAudience audience) {
        return switch (audience) {
            case MARKETING, MARKETING_NOT_PREREG -> MARKETING_FOOTER;
            case WINTER_PREREG_PURCHASE -> WINTER_PREREG_FOOTER;
            case ALL -> SERVICE_FOOTER;
        };
    }

    /** 본문 안쪽 폭. 560px 상자에서 좌우 20px씩을 뺀다. */
    static final int WIDTH = 520;

    /** [사진:키 옵션] 자리에 올린 사진을 넣고 앞뒤 글은 문단으로 나눈다. 한 줄 사진, 글 옆 사진은 MailHtml.layout이 그린다. */
    private static String paragraphs(String body) {
        return MailHtml.layout(body, t -> "<p style=\"margin:0 0 14px\">" + lines(t) + "</p>", WIDTH, null,
                "font-size:15px;line-height:1.7;color:#222");
    }

    private static String lines(String text) {
        return linkify(escape(text)).replace("\n", "<br>");
    }

    private static String linkify(String escaped) {
        Matcher m = URL.matcher(escaped);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String url = m.group();
            m.appendReplacement(out, Matcher.quoteReplacement(
                    "<a href=\"" + url + "\" style=\"color:#3a6ea5\">" + url + "</a>"));
        }
        m.appendTail(out);
        return out.toString();
    }

    static String escape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
