package com.qstory.backend.adminmail;

import static com.qstory.backend.adminmail.MailHtml.esc;
import static com.qstory.backend.adminmail.MailHtml.img;
import static com.qstory.backend.adminmail.MailHtml.inline;
import static com.qstory.backend.adminmail.MailHtml.plain;
import static com.qstory.backend.adminmail.WelcomeStyle.ACTION;
import static com.qstory.backend.adminmail.WelcomeStyle.BODY;
import static com.qstory.backend.adminmail.WelcomeStyle.BRAND;
import static com.qstory.backend.adminmail.WelcomeStyle.CARD_INNER;
import static com.qstory.backend.adminmail.WelcomeStyle.FONT;
import static com.qstory.backend.adminmail.WelcomeStyle.INK;
import static com.qstory.backend.adminmail.WelcomeStyle.LETTER;
import static com.qstory.backend.adminmail.WelcomeStyle.TEXT;
import static com.qstory.backend.adminmail.WelcomeStyle.YELLOW;
import static com.qstory.backend.adminmail.WelcomeStyle.bleed;
import static com.qstory.backend.adminmail.WelcomeStyle.multi;
import static com.qstory.backend.adminmail.WelcomeStyle.p;
import static com.qstory.backend.adminmail.WelcomeStyle.table;
import static com.qstory.backend.adminmail.WelcomeStyle.title;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 디자인된 가입 안내 메일 한 통(제목, 글자 본문, HTML 본문)을 만든다. 입력만으로 결과가 정해진다.
 *
 * <p>모양은 피그마 MAIL-01 웰컴 메일(2854:1217)이다. 01 환영 인사(보라 머리 그림), 02 인사말(흰 바탕), 03 서재 이용 방법(노랑),
 * 04 겨울방학 그림책 모험대(하늘색, 광고판만, EventBlockRenderer), 05 맺음말(편지 카드), 06 꼬리말(보라) 순서다.
 * 메일은 겹치기, 회전, 그림자를 못 그려서 장식이 겹친 부분(머리, 물결, 펼친 책과 카드 모서리, 작품 썸네일 등)은 시안에서 뽑은 그림이고,
 * 운영자가 고치는 글은 모두 HTML 글자다.
 *
 * <p>HTML은 메일 앱(Gmail, 네이버, 아웃룩, iOS 메일)에서 깨지지 않게 표 레이아웃과 인라인 스타일만 쓴다. 폭은 시안과 같은 640px이고
 * 좁은 화면에서는 이미지가 줄어든다. 시안 기본 그림은 cid:welcome-*(WelcomeMailImages), 관리자가 올린 사진은 cid:photo-키
 * (MailImageRepository)로 가리키고 보낼 때 함께 붙인다. imageIds는 HTML에 실제로 들어간 기본 그림만 담는다.
 * 운영자 문구는 모두 이스케이프한 뒤 문단·줄바꿈·**굵게**·https 링크만 살린다(MailHtml).
 *
 * <p>이벤트(slot)를 주면 광고판이다. 제목 앞에 (광고)를 붙이고 03 뒤에 이벤트 섹션을,
 * 꼬리말에 수신 거부 링크를 넣는다(HTML 꼬리말은 시안대로 로고, 안내 한 줄, 수신 거부 링크뿐이고 사업자 정보와 알림 설정 안내는 글자 본문에만 있다). slot이 null이면 기본판이다. 광고 문구가 한 줄도 없는 서비스 안내 메일이라
 * 이벤트 섹션, (광고), 사업자 정보, 수신 거부 안내를 모두 뺀다. 정보통신망법 제50조에서는 광고가 한 줄이라도 있으면 메일 전체가 광고다.
 */
public final class WelcomeMailRenderer {

    static final String AD_PREFIX = "(광고) ";
    private static final Pattern WELCOME_CID = Pattern.compile("cid:welcome-([a-z0-9-]+)");
    private static final String WHITE = "#ffffff";
    /** 서재 카드 본문 폭. 카드 왼쪽 안 여백 32px부터 책 끝 조각(book-tail) 앞까지. */
    private static final int LIBRARY_BODY = 438;

    public record Rendered(String subject, String text, String html, List<String> imageIds) {
        /** 올린 사진 키들. */
        java.util.Set<String> photoKeys() {
            return MailHtml.photoKeys(html);
        }

        AdminMailRenderer.Rendered plain() {
            return new AdminMailRenderer.Rendered(subject, text, html);
        }
    }

    private WelcomeMailRenderer() {}

    /** slot: 넣을 이벤트와 단계. null이면 기본판. */
    public static Rendered render(WelcomeContent c, MailEvent.Slot slot, String name) {
        return render(c, slot, name, false);
    }

    /**
     * marks가 true면 관리자 미리보기용이다. 본문 칸과 추가 칸마다 끌어다 놓을 자리(data-qs-gap="칸:번호")와
     * 사진 번호(data-qs-photo="칸:번호")를 붙이고, 빈 추가 칸도 놓을 자리 하나는 남긴다. 보내는 메일은 false로 그린다.
     */
    static Rendered render(WelcomeContent c, MailEvent.Slot slot, String name, boolean marks) {
        String who = name == null || name.isBlank() ? "회원" : name.trim();
        Fields x = new Fields(who, marks);
        boolean marketing = slot != null;
        String subject = c.subject().trim().replace(AdminMailRenderer.NAME_TOKEN, who);
        if (marketing && !subject.startsWith("(광고)")) subject = AD_PREFIX + subject;

        StringBuilder h = new StringBuilder(32_000);
        h.append("<!doctype html><html lang=\"ko\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<meta name=\"color-scheme\" content=\"light\"><title>").append(esc(subject)).append("</title></head>")
                .append("<body style=\"margin:0;padding:0;background:#f3f1fa;-webkit-text-size-adjust:100%\">")
                .append("<div style=\"display:none;max-height:0;overflow:hidden;opacity:0\">")
                .append(esc(firstSentence(c.intro(), who))).append("</div>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#f3f1fa\">")
                .append("<tr><td align=\"center\" style=\"padding:24px 0\">")
                .append("<table role=\"presentation\" width=\"640\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" bgcolor=\"#ffffff\"")
                .append(" style=\"width:100%;max-width:640px;background:#ffffff;word-break:keep-all;font-family:").append(FONT).append("\">");

        // 01 환영 인사. 로고, 제목, 큐돌이, 아래 물결까지 한 장의 그림이다.
        String hero = slotImg(c.heroImage(), "hero", "Q-Story에 오신 걸 환영해요!", 640, 688, "");
        if (!hero.isEmpty()) cell(h, WHITE, "padding:0", "", bleed(hero));
        x.extra(h, WHITE, "blockAfterLogo", c.blockAfterLogo(), "padding:24px 40px 0");
        x.extra(h, WHITE, "blockTop", c.blockTop(), "padding:24px 40px 0");

        // 02 인사말(첫 후킹 섹션). 가운데 정렬로 제목, 본문, 그림, 그림 아래 본문.
        // 시안 간격은 위 48, 사이 24, 문단 12, 아래 64다. 문단 아래 여백 12px가 섹션 사이 간격에 더해진다.
        cell(h, WHITE, "padding:48px 40px 0", "align=\"center\"",
                "<div style=\"margin:0 0 24px;font-size:32px;line-height:42px;font-weight:800;color:" + INK
                        + ";letter-spacing:-0.4px;text-align:center\">" + inline(c.greetingTitle(), who, BRAND) + "</div>"
                        + x.greeting("intro", c.intro()));
        String greeting = slotImg(c.greetingImage(), "greeting", "소파에서 보호자와 아이가 태블릿으로 그림책을 함께 읽어요.", 560, 373, "border-radius:32px");
        if (!greeting.isEmpty()) cell(h, WHITE, "padding:12px 40px 24px", "align=\"center\"", greeting);
        if (!c.introAfter().isBlank() || marks) cell(h, WHITE, "padding:0 40px", "align=\"center\"", x.greeting("introAfter", c.introAfter()));
        x.extra(h, WHITE, "blockAfterGreeting", c.blockAfterGreeting(), "padding:8px 40px 0");
        cell(h, WHITE, "padding:52px 0 0", "", bleed(img("wave-yellow", "", 640, 24)));

        // 03 서재 이용 방법
        cell(h, YELLOW, "padding:40px 40px 0", "align=\"center\"", title(c.benefitsTitle(), who, 32, 42, "center"));
        x.extra(h, YELLOW, "blockAfterBenefitsTitle", c.blockAfterBenefitsTitle(), "padding:20px 40px 0");

        // 서재 카드. 펼친 책이 카드 오른쪽 위 모서리에 걸쳐 섹션 끝까지 튀어나온다. 메일은 겹치기를 못 하니(음수 여백은 Gmail이 버린다)
        // 책과 그 뒤 노란 바탕, 카드 모서리를 시안에서 그대로 뽑아 세 조각으로 나눠 붙인다.
        // 1) openbook(239x192): 카드 위 66px부터 카드 제목 칸 끝(카드 위에서 126px)까지. 640px 폭의 401px 자리에서 시작한다.
        // 2) book-tail(90x31), book-edge(40x31): 본문 첫 줄 옆으로 내려온 책 끝. 카드 안쪽 조각과 오른쪽 노란 여백 조각이다.
        // 그래서 서재 본문 칸은 책 끝을 피해 438px다. 좁은 화면에서는 칸 폭을 비율로 잡아 그림과 함께 줄어든다.
        String gutter = "font-size:0;line-height:0\">&nbsp;</td>";
        cell(h, YELLOW, "padding:6px 0 0", "", table("", "",
                "<tr><td colspan=\"2\" width=\"401\" height=\"66\" style=\"width:62.65%;height:66px;" + gutter
                        + "<td rowspan=\"2\" width=\"239\" valign=\"top\" style=\"width:37.35%;font-size:0;line-height:0\">"
                        + img("openbook", "", 239, 192) + "</td></tr>"
                        + "<tr><td width=\"40\" style=\"width:6.25%;" + gutter
                        + "<td valign=\"top\" bgcolor=\"#ffffff\" style=\"background:#ffffff;border-radius:32px 0 0 0;padding:36px 0 16px 32px\">"
                        + title(c.libraryTitle(), who, 26, 36, "left") + "</td></tr>")
                + table("", "", "<tr><td width=\"40\" style=\"width:6.25%;" + gutter
                        + "<td valign=\"top\" bgcolor=\"#ffffff\" style=\"background:#ffffff;padding:0 0 0 32px\">"
                        + x.card("libraryBody", c.libraryBody(), LIBRARY_BODY) + "</td>"
                        + "<td width=\"90\" valign=\"top\" bgcolor=\"#ffffff\" style=\"width:14.06%;background:#ffffff;font-size:0;line-height:0\">"
                        + img("book-tail", "", 90, 31) + "</td>"
                        + "<td width=\"40\" valign=\"top\" style=\"width:6.25%;font-size:0;line-height:0\">" + img("book-edge", "", 40, 31) + "</td></tr>"));
        StringBuilder library = new StringBuilder()
                .append("<div style=\"padding:0 0 16px;font-size:0;line-height:0\">")
                .append(img("library-books", "《나 대신 좀 자 줘!》와 《헨젤과 그레텔》 표지", CARD_INNER, 288)).append("</div>")
                .append(WelcomeStyle.pill(c.buttonLabel(), c.buttonUrl(), who, ACTION, WHITE));
        cell(h, YELLOW, "padding:0 40px", "", table(" bgcolor=\"#ffffff\"", "background:#ffffff;border-radius:0 0 32px 32px",
                "<tr><td style=\"padding:0 32px 32px\">" + library + "</td></tr>"));
        x.extra(h, YELLOW, "blockAfterLibrary", c.blockAfterLibrary(), "padding:24px 40px 0");

        StringBuilder report = new StringBuilder()
                .append("<div style=\"padding:0 0 16px\">").append(title(c.reportTitle(), who, 26, 36, "left")).append("</div>")
                .append(x.card("reportBody", c.reportBody()));
        String chat = slotImg(c.reportImage(), "report-chat", "큐돌이와 아이가 나눈 대화 예시", CARD_INNER, 228, "border-radius:24px");
        if (!chat.isEmpty()) report.append("<div style=\"padding:0 0 16px\">").append(chat).append("</div>");
        report.append(tip(c.reportTip(), who)).append(caption(c.reportCaption(), who));
        cell(h, YELLOW, "padding:72px 40px 0", "", card(report.toString()));
        x.extra(h, YELLOW, "blockAfterReport", c.blockAfterReport(), "padding:24px 40px 0");

        StringBuilder works = new StringBuilder()
                .append("<div style=\"padding:0 0 16px\">").append(title(c.worksTitle(), who, 26, 36, "left")).append("</div>")
                .append(x.card("worksBody", c.worksBody()))
                .append(table("", "margin:24px 0 0", "<tr>"
                        + work(c.workImage1(), "thumb-robot", c.workLabel1(), who, "#bfe4ff")
                        + "<td width=\"12\" style=\"font-size:0\">&nbsp;</td>"
                        + work(c.workImage2(), "thumb-reporter", c.workLabel2(), who, "#ffeea8")
                        + "<td width=\"12\" style=\"font-size:0\">&nbsp;</td>"
                        + work(c.workImage3(), "thumb-author", c.workLabel3(), who, "#d5c5f5") + "</tr>"))
                .append(caption(c.worksCaption(), who));
        cell(h, YELLOW, "padding:72px 40px 0", "", card(works.toString()));
        x.extra(h, YELLOW, "blockAfterWorks", c.blockAfterWorks(), "padding:24px 40px 0");
        cell(h, YELLOW, "padding:22px 0 0", "", bleed(img("playroom", "곰 인형이 책을 읽는 놀이방", 640, 274)));

        // 04 이벤트 안내(광고판만)
        if (marketing) {
            cell(h, WHITE, "padding:0", "", bleed(img("wave-sky", "", 640, 24)));
            cell(h, WHITE, "padding:0", "", EventBlockRenderer.html(slot.event().block(), slot.phase(), who));
            cell(h, WHITE, "padding:0", "", bleed(img("wave-night", "", 640, 24)));
            x.extra(h, WHITE, "blockAfterEvent", c.blockAfterEvent(), "padding:24px 40px 0");
        } else {
            cell(h, WHITE, "padding:0", "", bleed(img("wave-white", "", 640, 24)));
        }

        // 05 맺음말. 시안(MAIL-01·02)대로 그림 없이 연보라 편지 카드 하나다.
        x.extra(h, WHITE, "blockBeforeClosing", c.blockBeforeClosing(), "padding:24px 40px 0");
        StringBuilder closing = new StringBuilder()
                .append("<div style=\"padding:0 0 16px\">").append(title(c.closingTitle(), who, 26, 36, "left")).append("</div>")
                .append(x.card("closingBody", c.closingBody()))
                .append(x.card("blockBeforeSignature", c.blockBeforeSignature()));
        if (!c.signOff().isBlank()) closing.append(p(MailHtml.withoutPhotos(MailHtml.normalize(c.signOff(), who)), BODY, INK));
        closing.append("<p style=\"margin:0;font-size:20px;line-height:30px;font-weight:700;color:").append(BRAND).append("\">")
                .append(inline(c.signature(), who, BRAND)).append("</p>");
        cell(h, WHITE, "padding:64px 40px 64px", "",
                table(" bgcolor=\"" + LETTER + "\"", "background:" + LETTER + ";border-radius:32px",
                        "<tr><td style=\"padding:64px 40px 40px\">" + closing + "</td></tr>"));
        x.extra(h, WHITE, "blockAfterClosing", c.blockAfterClosing(), "padding:0 40px 40px");

        // 06 꼬리말
        // 시안대로 로고, 안내 한 줄, (광고판이면) 수신 거부 링크만 둔다. 사업자 정보와 알림 설정 안내는 글자 본문에 남긴다.
        String small = "font-size:14px;line-height:21px;color:#ffffff";
        StringBuilder foot = new StringBuilder()
                .append("<div style=\"padding:0 0 12px;font-size:0;line-height:0\">").append(img("footer-logo", "Q-Story", 140, 51)).append("</div>")
                .append("<div style=\"").append(small).append("\">Q-Story · ")
                .append(marketing ? "광고성 이메일 수신에 동의하신 보호자님께 보내 드려요." : "Q-Story 회원께 보내드리는 서비스 안내 메일이에요.")
                .append("</div>");
        if (marketing) {
            foot.append("<div style=\"padding:12px 0 0\"><a href=\"").append(esc(c.unsubscribeUrl().trim()))
                    .append("\" style=\"font-size:14px;line-height:20px;color:#ffffff;font-weight:700;text-decoration:none;border-bottom:1px solid #ffffff\">")
                    .append("광고 메일 수신 거부 / Unsubscribe</a></div>");
        }
        cell(h, ACTION, "padding:40px", "align=\"center\"", foot.toString());

        h.append("</table></td></tr></table></body></html>");
        String html = h.toString();
        return new Rendered(subject, text(c, slot, who), html, welcomeIds(html));
    }

    /** HTML을 못 보는 메일 앱용 글자 본문. */
    private static String text(WelcomeContent c, MailEvent.Slot slot, String who) {
        boolean marketing = slot != null;
        StringBuilder t = new StringBuilder();
        extraText(t, c.blockAfterLogo(), who);
        extraText(t, c.blockTop(), who);
        t.append(plain(c.greetingTitle(), who)).append("\n\n").append(plain(c.intro(), who)).append("\n\n");
        extraText(t, c.introAfter(), who);
        extraText(t, c.blockAfterGreeting(), who);
        t.append(oneLine(c.benefitsTitle(), who)).append("\n\n");
        extraText(t, c.blockAfterBenefitsTitle(), who);
        t.append("■ ").append(oneLine(c.libraryTitle(), who)).append("\n").append(plain(c.libraryBody(), who)).append("\n")
                .append(plain(c.buttonLabel(), who)).append(": ").append(c.buttonUrl().trim()).append("\n\n");
        extraText(t, c.blockAfterLibrary(), who);
        t.append("■ ").append(oneLine(c.reportTitle(), who)).append("\n").append(plain(c.reportBody(), who)).append("\n\n");
        extraText(t, c.reportTip(), who);
        extraText(t, c.blockAfterReport(), who);
        t.append("■ ").append(oneLine(c.worksTitle(), who)).append("\n").append(plain(c.worksBody(), who)).append("\n\n");
        extraText(t, c.blockAfterWorks(), who);
        if (marketing) {
            t.append(EventBlockRenderer.text(slot.event().block(), slot.phase(), who));
            extraText(t, c.blockAfterEvent(), who);
        }
        extraText(t, c.blockBeforeClosing(), who);
        t.append(oneLine(c.closingTitle(), who)).append("\n").append(plain(c.closingBody(), who)).append("\n\n");
        extraText(t, c.blockBeforeSignature(), who);
        if (!c.signOff().isBlank()) t.append(oneLine(c.signOff(), who)).append("\n");
        t.append(plain(c.signature(), who)).append("\n\n");
        extraText(t, c.blockAfterClosing(), who);
        t.append("----\n")
                .append(marketing ? "광고성 이메일 수신에 동의하신 보호자님께 보내 드려요.\n" + plain(c.businessInfo(), who)
                        + "\n수신 거부: " + c.unsubscribeUrl().trim() + " (로그인 후 마이페이지 > 알림 설정에서 마케팅 알림 끄기)"
                        : "Q-Story 회원께 보내드리는 서비스 안내 메일이에요.")
                .append("\n");
        return t.toString();
    }

    /** 글자 본문에서는 시안용 줄바꿈을 띄어쓰기로 편다. */
    private static String oneLine(String text, String who) {
        return plain(text, who).replace("\n", " ");
    }

    /** 글자 본문의 추가 칸. 사진만 있으면 남는 글이 없어 건너뛴다. */
    private static void extraText(StringBuilder t, String text, String who) {
        String p = plain(text, who);
        if (!p.isBlank()) t.append(p).append("\n\n");
    }

    /** 640px 표의 한 줄. 섹션 바탕색을 칸에 칠한다. */
    private static void cell(StringBuilder h, String bg, String padding, String attrs, String inner) {
        h.append("<tr><td ").append(attrs).append(attrs.isEmpty() ? "" : " ").append("bgcolor=\"").append(bg)
                .append("\" style=\"background:").append(bg).append(";").append(padding).append("\">").append(inner).append("</td></tr>");
    }

    /** 노랑 섹션의 흰 카드. */
    private static String card(String inner) {
        return table(" bgcolor=\"#ffffff\"", "background:#ffffff;border-radius:32px",
                "<tr><td style=\"padding:36px 32px 32px\">" + inner + "</td></tr>");
    }

    /** 본문 칸과 추가 칸 그리기. marks면 미리보기용 표시를 붙인다(render 참고). */
    private record Fields(String who, boolean marks) {

        /** 섹션 사이 추가 칸. 예전 본문 모양(15px, 굵게는 보라) 그대로다. */
        String body(String field, String text) {
            return MailHtml.paras(text, who, BRAND, WelcomeStyle.CARD, marks ? field : null);
        }

        /** 카드 안 본문. 18px 회색이고 **굵게**는 진한 글씨다. */
        String card(String field, String text) {
            return card(field, text, CARD_INNER);
        }

        String card(String field, String text, int width) {
            return MailHtml.layout(MailHtml.normalize(text, who), t -> p(t, BODY, INK), width, marks ? field : null, BODY);
        }

        /**
         * 인사 칸. 가운데 정렬이고, 줄마다 **굵게**로 감싼 문단은 보라색 큰 글씨, 문단 일부의 **굵게**는 같은 색 굵은 글씨다.
         * 그림 아래 본문(introAfter)의 보라 문단은 섹션을 맺는 문장이라 한 단계 더 크다(시안 20px, 22.5px).
         */
        String greeting(String field, String text) {
            boolean closing = "introAfter".equals(field);
            return MailHtml.layout(MailHtml.normalize(text, who), t -> greetingPara(t, closing), 560,
                    marks ? field : null, BODY + ";text-align:center");
        }

        /** 섹션 사이 추가 칸. 비어 있으면 줄을 만들지 않는다. 미리보기에서는 비어도 놓을 자리만 있는 얇은 줄을 둔다. */
        void extra(StringBuilder h, String bg, String field, String text, String padding) {
            if (!text.isBlank()) cell(h, bg, padding, "", body(field, text));
            else if (marks) cell(h, bg, "padding:0 40px", "", body(field, ""));
        }
    }

    /** 인사 칸 문단 하나. 문단 사이는 시안대로 12px다. closing이면 보라 문단을 한 단계 크게 쓴다. */
    static String greetingPara(String text, boolean closing) {
        if (WelcomeStyle.wholeBold(text)) {
            String size = closing ? "font-size:22.5px;line-height:33px;letter-spacing:-0.45px" : "font-size:20px;line-height:30px;letter-spacing:-0.4px";
            return p(text.replace("**", ""), size + ";font-weight:800;color:" + BRAND
                    + ";text-align:center;margin:0 0 12px", BRAND);
        }
        return p(text, BODY + ";text-align:center;margin:0 0 12px", TEXT);
    }

    /**
     * 리포트 카드 아래 예시. 문단이 둘 이상이면 마지막 문단이 보호자 말풍선(보라)이 되고 앞 문단은 안내 글이다.
     * 한 문단뿐이면 안내 글로만 나온다.
     */
    private static String tip(String text, String who) {
        String s = MailHtml.withoutPhotos(MailHtml.normalize(text, who));
        if (s.isBlank()) return "";
        List<String> paras = Arrays.stream(s.split("\n{2,}")).map(String::strip).filter(x -> !x.isEmpty()).toList();
        if (paras.size() == 1) return p(paras.get(0), BODY, INK);
        StringBuilder out = new StringBuilder();
        for (String para : paras.subList(0, paras.size() - 1)) out.append(p(para, BODY, INK));
        return out.append(table("", "", "<tr><td width=\"79\" valign=\"bottom\" style=\"padding:0 12px 0 0;font-size:0;line-height:0\">"
                + img("mom", "보호자", 79, 80) + "</td><td valign=\"bottom\">"
                + table("", "", "<tr><td bgcolor=\"" + ACTION + "\" style=\"background:" + ACTION + ";border-radius:24px 24px 24px 4px;"
                        + "padding:16px 24px;font-size:20px;line-height:30px;font-weight:700;color:#ffffff\">"
                        + MailHtml.format(paras.get(paras.size() - 1), WelcomeStyle.HIGHLIGHT) + "</td></tr>")
                + "</td></tr>")).toString();
    }

    /**
     * 작품 칸 하나. 위쪽 썸네일(연한 바탕에 기운 작품 카드, 157x132)은 시안에서 뽑은 그림이고 아래 이름 칸은 HTML 글자다.
     * 관리자가 사진을 올리면 같은 폭으로 썸네일 자리에 들어간다.
     */
    private static String work(String choice, String id, String label, String who, String bg) {
        String src = choice.isEmpty() ? "welcome-" + id : WelcomeContent.IMAGE_NONE.equals(choice) ? null : "photo-" + choice;
        String img = src == null ? "" : "<img src=\"cid:" + src + "\" alt=\"" + esc(plain(label, who)) + "\" width=\"157\""
                + " style=\"display:block;width:100%;max-width:157px;height:auto;border:0;border-radius:20px 20px 0 0\">";
        return "<td width=\"157\" valign=\"top\" align=\"center\" bgcolor=\"" + bg + "\" style=\"background:" + bg + ";border-radius:20px\">"
                + img
                + "<div style=\"padding:" + (img.isEmpty() ? "14px" : "12px") + " 4px 14px;font-size:18px;line-height:26px;font-weight:700;color:" + INK + "\">"
                + inline(label, who, INK) + "</div></td>";
    }

    /** 사진 자리 하나. 빈 값이면 시안 기본 사진, none이면 빈 글자, 키면 올린 사진을 같은 폭으로. */
    private static String slotImg(String choice, String id, String alt, int width, int height, String radius) {
        if (choice.isEmpty()) return img(id, alt, width, height);
        if (WelcomeContent.IMAGE_NONE.equals(choice)) return "";
        return "<img src=\"cid:photo-" + choice + "\" alt=\"" + esc(alt) + "\" width=\"" + width + "\""
                + " style=\"display:block;width:100%;max-width:" + width + "px;height:auto;border:0;outline:none;text-decoration:none;"
                + "margin:0 auto;" + radius + "\">";
    }

    /** HTML이 쓰는 시안 기본 그림(cid:welcome-*). */
    static List<String> welcomeIds(String html) {
        Matcher m = WELCOME_CID.matcher(html);
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        while (m.find()) ids.add(m.group(1));
        return List.copyOf(ids);
    }

    private static String caption(String text, String who) {
        if (text.isBlank()) return "";
        return "<div style=\"padding:12px 0 0;text-align:center;font-size:14px;line-height:20px;color:" + TEXT + "\">" + inline(text, who, INK) + "</div>";
    }

    private static String firstSentence(String intro, String who) {
        String p = plain(intro, who).split("\n")[0];
        return p.length() > 90 ? p.substring(0, 90) : p;
    }

}
