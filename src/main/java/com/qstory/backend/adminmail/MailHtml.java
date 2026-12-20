package com.qstory.backend.adminmail;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 디자인된 메일(가입 안내, 이벤트 블록)이 같이 쓰는 HTML 조각과 글 다듬기.
 *
 * <p>운영자 문구는 모두 이스케이프한 뒤 문단·줄바꿈·**굵게**·https 링크만 살린다. 표 레이아웃과 인라인 스타일만 쓴다.
 * {이름}은 받는 사람 이름으로 바꾼다.
 *
 * <p>본문 칸(paras)에는 관리자가 올린 사진을 [사진:키 옵션...]으로 넣는다. 그 자리에 사진이 들어간다. 옵션은 빈칸으로 나눠
 * 아무 순서로 쓴다. 왼쪽·가운데·오른쪽은 정렬(기본 가운데), 10%~100%는 칸 폭 대비 크기(기본 원래 크기, 칸보다 크면 칸 폭),
 * https 주소는 사진을 눌렀을 때 갈 곳이다. 글옆을 쓰면 바로 뒤 글과 나란히 놓는다(크기는 사진 칸 폭).
 * 같은 줄에 빈칸만 두고 이어 쓴 사진들은 한 줄에 나란히 놓는다. 예: [사진:abcd2345 왼쪽 50% https://qstory.ai.kr]. 사진은 cid:photo-키로 가리키고 보낼 때 MailImageRepository의 파일을 붙인다.
 * 한 줄 칸(lines, inline)과 글자 본문(plain)에서는 사진 표시를 지운다.
 */
final class MailHtml {

    static final String FONT = "'Pretendard','Apple SD Gothic Neo','Malgun Gothic','맑은 고딕',sans-serif";
    static final String PURPLE = "#6a4ee0";
    static final String INK = "#1f1d2b";
    static final String TEXT = "#4a4858";
    static final String MUTED = "#8a8798";
    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*");
    private static final Pattern URL = Pattern.compile("https://[^\\s<>\"']+");
    /** [사진:키 옵션...]. 키는 영문 소문자·숫자 8자. 옵션 낱말은 PhotoMark.parse가 읽는다. */
    static final Pattern PHOTO = Pattern.compile("\\[사진:([a-z0-9]{8})((?:[ \\t]+[^\\s\\]]+)*)[ \\t]*\\]");
    private static final Pattern LINK = Pattern.compile("https://[^\\s<>\"'\\]]+");
    private static final Pattern WIDTH = Pattern.compile("([1-9][0-9]?|100)%");
    /** 사진 표시처럼 생긴 모든 것. 모양이 틀린 표시를 찾아 알려 주는 데 쓴다. */
    static final Pattern PHOTO_MARK = Pattern.compile("\\[사진:[^\\]\\n]*\\]?");
    private static final Pattern PHOTO_CID = Pattern.compile("cid:photo-([a-z0-9]{8})");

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

    /** 가입 안내 메일 본문 칸 안쪽 폭(600px에서 좌우 32px). */
    static final int WELCOME_WIDTH = 536;

    static String paras(String text, String who) {
        return paras(text, who, PURPLE, WELCOME_WIDTH, null);
    }

    static String paras(String text, String who, String strong, int width) {
        return paras(text, who, strong, width, null);
    }

    /**
     * 본문 칸 하나. field를 주면 관리자 미리보기용으로 끌어다 놓을 자리(data-qs-gap)와 사진 번호(data-qs-photo)를 붙인다.
     * 보내는 메일에는 field 없이 그린다.
     */
    static String paras(String text, String who, String strong, int width, String field) {
        return layout(normalize(text, who), t -> para(t, strong), width, field,
                "font-size:15px;line-height:1.75;color:" + TEXT);
    }

    private static String para(String text, String strong) {
        return "<p style=\"margin:0 0 12px;font-size:15px;line-height:1.75;color:" + TEXT + "\">" + format(text, strong) + "</p>";
    }

    /** 본문을 이루는 덩어리. 글 문단, 한 줄에 놓인 사진들(한 장이어도 된다), 글 옆 사진. */
    sealed interface Unit permits Text, Photos, Side {}

    record Text(String text) implements Unit {}

    record Photos(List<PhotoMark> marks) implements Unit {}

    record Side(PhotoMark mark, String text) implements Unit {}

    /**
     * 본문을 덩어리로 나눈다. 빈 줄로 문단을 나누고, 문단 안에서 사진 표시 앞뒤 글을 따로 둔다.
     * 사진 표시 사이에 빈칸만 있으면(같은 줄) 한 줄 사진으로 묶는다. 혼자 있는 사진에 글옆을 쓰면 바로 뒤 글과 짝을 짓는다.
     * FE mail-photo.ts photoUnits와 같은 규칙이다. 미리보기의 놓을 자리 번호가 이 순서를 따른다.
     */
    static List<Unit> units(String text) {
        List<Unit> out = new ArrayList<>();
        for (String block : text.split("\n{2,}")) {
            if (block.isBlank()) continue;
            List<Object> pieces = new ArrayList<>();
            Matcher m = PHOTO.matcher(block);
            int at = 0;
            while (m.find()) {
                String between = block.substring(at, m.start());
                Object last = pieces.isEmpty() ? null : pieces.get(pieces.size() - 1);
                if (last instanceof List<?> row && at > 0 && between.matches("[ \\t]*")) {
                    @SuppressWarnings("unchecked") List<PhotoMark> marks = (List<PhotoMark>) row;
                    marks.add(PhotoMark.of(m));
                } else {
                    if (!between.isBlank()) pieces.add(between.strip());
                    List<PhotoMark> marks = new ArrayList<>();
                    marks.add(PhotoMark.of(m));
                    pieces.add(marks);
                }
                at = m.end();
            }
            String rest = block.substring(at);
            if (!rest.isBlank()) pieces.add(rest.strip());
            for (int i = 0; i < pieces.size(); i++) {
                Object piece = pieces.get(i);
                if (piece instanceof String t) {
                    out.add(new Text(t));
                    continue;
                }
                @SuppressWarnings("unchecked") List<PhotoMark> marks = (List<PhotoMark>) piece;
                if (marks.size() == 1 && marks.get(0).side() && i + 1 < pieces.size() && pieces.get(i + 1) instanceof String t) {
                    out.add(new Side(marks.get(0), t));
                    i++;
                } else {
                    out.add(new Photos(List.copyOf(marks)));
                }
            }
        }
        return out;
    }

    /** 덩어리마다 그린다. field가 있으면 덩어리 사이마다 놓을 자리를, 사진마다 칸 안 순번을 붙인다. */
    static String layout(String text, Function<String, String> para, int width, String field, String textStyle) {
        StringBuilder out = new StringBuilder();
        List<Unit> list = units(text);
        int photo = 0;
        for (int i = 0; i < list.size(); i++) {
            gap(out, field, i);
            Unit u = list.get(i);
            if (u instanceof Text t) {
                out.append(para.apply(t.text()));
            } else if (u instanceof Photos p && p.marks().size() == 1) {
                out.append(photo(p.marks().get(0), tag(field, photo++)));
            } else if (u instanceof Photos p) {
                for (int from = 0; from < p.marks().size(); from += ROW_MAX) {
                    List<PhotoMark> chunk = p.marks().subList(from, Math.min(p.marks().size(), from + ROW_MAX));
                    out.append(row(chunk, width, field, photo));
                    photo += chunk.size();
                }
            } else if (u instanceof Side s) {
                out.append(side(s, width, para, textStyle, tag(field, photo++)));
            }
        }
        gap(out, field, list.size());
        return out.toString();
    }

    /** 한 줄에 놓는 사진 수. 더 많으면 다음 줄로 넘긴다. */
    static final int ROW_MAX = 4;

    private static void gap(StringBuilder out, String field, int index) {
        if (field != null) out.append("<div data-qs-gap=\"").append(field).append(':').append(index).append("\"></div>");
    }

    private static String tag(String field, int index) {
        return field == null ? "" : " data-qs-photo=\"" + field + ":" + index + "\"";
    }

    /** 사진 표시 하나의 뜻. align은 left, center, right. width는 칸 폭 대비 %이고 0이면 원래 크기. link는 없으면 null. side면 바로 뒤 글 옆에 둔다. */
    record PhotoMark(String key, String align, int width, String link, boolean side) {

        PhotoMark(String key, String align, int width, String link) {
            this(key, align, width, link, false);
        }

        /** 옵션 낱말을 읽는다. 모르는 낱말이 있거나 같은 종류를 두 번 쓰면 null. */
        static PhotoMark parse(String key, String options) {
            String align = null;
            int width = 0;
            String link = null;
            boolean side = false;
            String rest = options == null ? "" : options.strip();
            if (!rest.isEmpty()) {
                for (String word : rest.split("[ \\t]+")) {
                    String a = switch (word) {
                        case "왼쪽" -> "left";
                        case "가운데" -> "center";
                        case "오른쪽" -> "right";
                        default -> null;
                    };
                    Matcher w = WIDTH.matcher(word);
                    if (a != null && align == null) align = a;
                    else if (w.matches() && width == 0 && Integer.parseInt(w.group(1)) >= 10) width = Integer.parseInt(w.group(1));
                    else if (LINK.matcher(word).matches() && link == null) link = word;
                    else if (SIDE.equals(word) && !side) side = true;
                    else return null;
                }
            }
            return new PhotoMark(key, align == null ? "center" : align, width, link, side);
        }

        /** 검사를 통과한 표시만 그리지만, 혹시 틀린 옵션이 와도 기본 모양으로 그린다. */
        static PhotoMark of(Matcher m) {
            PhotoMark mark = parse(m.group(1), m.group(2));
            return mark != null ? mark : new PhotoMark(m.group(1), "center", 0, null, false);
        }
    }

    /** 글 옆에 두라는 옵션 낱말. */
    static final String SIDE = "글옆";

    static String photo(Matcher m) {
        return photo(PhotoMark.of(m), "");
    }

    static String photo(PhotoMark p) {
        return photo(p, "");
    }

    /**
     * 사진 한 장. 크기를 안 정하면 원래 크기로 두되 칸보다 크면 칸 폭에 맞춘다. 정렬은 감싸는 칸의 align과 text-align으로 해서
     * CSS를 덜 읽는 메일 앱(아웃룩)에서도 맞게 한다. 글이 사진을 감싸 흐르는 배치(float)는 메일 앱마다 깨져서 쓰지 않는다.
     */
    static String photo(PhotoMark p, String attrs) {
        String size = p.width() > 0 ? "width:" + p.width() + "%;" : "width:auto;";
        String img = "<img src=\"cid:photo-" + p.key() + "\" alt=\"\"" + attrs + " style=\"display:inline-block;" + size + "max-width:100%;height:auto;"
                + "border:0;outline:none;text-decoration:none;vertical-align:bottom;border-radius:10px\">";
        return "<div align=\"" + p.align() + "\" style=\"margin:4px 0 16px;text-align:" + p.align() + "\">" + linked(p, img) + "</div>";
    }

    private static String linked(PhotoMark p, String img) {
        if (p.link() == null) return img;
        return "<a href=\"" + esc(p.link()) + "\" target=\"_blank\" style=\"text-decoration:none\">" + img + "</a>";
    }

    /**
     * 사진 여러 장을 한 줄에. 칸마다 inline-block이라 칸이 모자라는 휴대폰에서는 아래로 쌓인다.
     * 아웃룩(데스크톱)은 max-width를 무시해서 조건부 주석 안의 표로 칸을 나눈다.
     */
    static String row(List<PhotoMark> marks, int width, String field, int first) {
        int n = marks.size();
        int cell = width / n;
        StringBuilder out = new StringBuilder("<div style=\"margin:4px 0 16px;font-size:0;line-height:0;text-align:center\">")
                .append("<!--[if mso]><table role=\"presentation\" width=\"").append(width)
                .append("\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr><![endif]-->");
        for (int i = 0; i < n; i++) {
            PhotoMark p = marks.get(i);
            String img = "<img src=\"cid:photo-" + p.key() + "\" alt=\"\"" + tag(field, first + i) + " width=\"" + (cell - 8) + "\""
                    + " style=\"display:block;width:100%;height:auto;border:0;outline:none;text-decoration:none;border-radius:10px\">";
            out.append("<!--[if mso]><td width=\"").append(cell).append("\" valign=\"top\"><![endif]-->")
                    .append("<div style=\"display:inline-block;width:100%;max-width:").append(cell).append("px;vertical-align:top\">")
                    .append("<div style=\"padding:4px\">").append(linked(p, img)).append("</div></div>")
                    .append("<!--[if mso]></td><![endif]-->");
        }
        return out.append("<!--[if mso]></tr></table><![endif]--></div>").toString();
    }

    /**
     * 사진과 바로 뒤 글을 나란히. 왼쪽이 기본이고 오른쪽을 고르면 사진이 오른쪽에 간다. 크기는 사진 칸 폭(20~70%, 기본 40%)이다.
     * 휴대폰처럼 좁으면 사진이 위, 글이 아래로 쌓인다. 오른쪽 배치는 dir=rtl로 순서만 뒤집어 쌓일 때도 사진이 먼저 오게 한다.
     */
    static String side(Side s, int width, Function<String, String> para, String textStyle, String attrs) {
        PhotoMark p = s.mark();
        boolean right = "right".equals(p.align());
        int pct = p.width() > 0 ? Math.max(20, Math.min(70, p.width())) : 40;
        int pw = width * pct / 100;
        int tw = width - pw;
        String img = "<img src=\"cid:photo-" + p.key() + "\" alt=\"\"" + attrs + " width=\"" + (pw - 16) + "\""
                + " style=\"display:block;width:100%;height:auto;border:0;outline:none;text-decoration:none;border-radius:10px\">";
        String pad = right ? "padding:4px 0 12px 16px" : "padding:4px 16px 12px 0";
        return "<div dir=\"" + (right ? "rtl" : "ltr") + "\" style=\"margin:0 0 4px;font-size:0;line-height:0;text-align:left\">"
                + "<!--[if mso]><table role=\"presentation\" width=\"" + width + "\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" dir=\""
                + (right ? "rtl" : "ltr") + "\"><tr><td width=\"" + pw + "\" valign=\"top\" dir=\"ltr\"><![endif]-->"
                + "<div dir=\"ltr\" style=\"display:inline-block;width:100%;max-width:" + pw + "px;vertical-align:top\">"
                + "<div style=\"" + pad + "\">" + linked(p, img) + "</div></div>"
                + "<!--[if mso]></td><td width=\"" + tw + "\" valign=\"top\" dir=\"ltr\"><![endif]-->"
                + "<div dir=\"ltr\" style=\"display:inline-block;width:100%;max-width:" + tw + "px;vertical-align:top;text-align:left;" + textStyle + "\">"
                + para.apply(s.text()) + "</div>"
                + "<!--[if mso]></td></tr></table><![endif]--></div>";
    }

    /** HTML이 가리키는 올린 사진 키들(나온 순서, 중복 없이). */
    static Set<String> photoKeys(String html) {
        Set<String> keys = new LinkedHashSet<>();
        Matcher m = PHOTO_CID.matcher(html);
        while (m.find()) keys.add(m.group(1));
        return keys;
    }

    /**
     * 사진 표시처럼 생겼는데 모양이 틀린 것([사진:abc], 닫는 괄호 빠짐, http 주소)이 있으면 막는다.
     * 그냥 두면 메일에 글자 그대로 찍혀서 보내기 전에 알려 준다.
     */
    static void requirePhotoMarks(String label, String text) {
        Matcher m = PHOTO_MARK.matcher(text);
        while (m.find()) {
            Matcher whole = PHOTO.matcher(m.group());
            if (!whole.matches() || PhotoMark.parse(whole.group(1), whole.group(2)) == null) {
                throw WelcomeContent.invalid(label + "의 사진 표시 " + m.group().strip()
                        + " 모양이 틀렸어요. [사진:키]에 왼쪽·가운데·오른쪽, 10~100%, 글옆, https 주소 중 필요한 것만 띄어 써 주세요.");
            }
        }
    }

    /** 한 줄 칸과 글자 본문용. 사진 표시를 지우고 그 때문에 생긴 빈 줄을 줄인다. */
    static String withoutPhotos(String text) {
        return PHOTO.matcher(text).replaceAll("").replaceAll("[ \\t]+\n", "\n").replaceAll("\n{3,}", "\n\n").strip();
    }

    static String lines(String text, String who) {
        return format(withoutPhotos(normalize(text, who)), PURPLE);
    }

    static String inline(String text, String who) {
        return inline(text, who, PURPLE);
    }

    static String inline(String text, String who, String strong) {
        return format(withoutPhotos(normalize(text, who)).replace("\n", " "), strong);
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
        return withoutPhotos(normalize(text, who)).replace("**", "");
    }

    static String esc(String s) {
        return AdminMailRenderer.escape(s);
    }
}
