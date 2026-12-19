package com.qstory.backend.adminmail;

import java.util.LinkedHashSet;
import java.util.Set;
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
 * https 주소는 사진을 눌렀을 때 갈 곳이다. 예: [사진:abcd2345 왼쪽 50% https://qstory.ai.kr]. 사진은 cid:photo-키로 가리키고 보낼 때 MailImageRepository의 파일을 붙인다.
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

    static String paras(String text, String who) {
        return paras(text, who, PURPLE);
    }

    static String paras(String text, String who, String strong) {
        StringBuilder out = new StringBuilder();
        for (String block : normalize(text, who).split("\n{2,}")) {
            if (block.isBlank()) continue;
            // 사진 표시가 있으면 그 앞뒤 글을 문단으로 나누고 사이에 사진을 둔다.
            Matcher m = PHOTO.matcher(block);
            int at = 0;
            while (m.find()) {
                para(out, block.substring(at, m.start()), strong);
                out.append(photo(m));
                at = m.end();
            }
            para(out, block.substring(at), strong);
        }
        return out.toString();
    }

    private static void para(StringBuilder out, String text, String strong) {
        String t = text.strip();
        if (t.isEmpty()) return;
        out.append("<p style=\"margin:0 0 12px;font-size:15px;line-height:1.75;color:").append(TEXT).append("\">")
                .append(format(t, strong)).append("</p>");
    }

    /** 사진 표시 하나의 뜻. align은 left, center, right. width는 칸 폭 대비 %이고 0이면 원래 크기. link는 없으면 null. */
    record PhotoMark(String key, String align, int width, String link) {

        /** 옵션 낱말을 읽는다. 모르는 낱말이 있거나 같은 종류를 두 번 쓰면 null. */
        static PhotoMark parse(String key, String options) {
            String align = null;
            int width = 0;
            String link = null;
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
                    else return null;
                }
            }
            return new PhotoMark(key, align == null ? "center" : align, width, link);
        }

        /** 검사를 통과한 표시만 그리지만, 혹시 틀린 옵션이 와도 기본 모양으로 그린다. */
        static PhotoMark of(Matcher m) {
            PhotoMark mark = parse(m.group(1), m.group(2));
            return mark != null ? mark : new PhotoMark(m.group(1), "center", 0, null);
        }
    }

    static String photo(Matcher m) {
        return photo(PhotoMark.of(m));
    }

    /**
     * 사진 한 장. 크기를 안 정하면 원래 크기로 두되 칸보다 크면 칸 폭에 맞춘다. 정렬은 감싸는 칸의 align과 text-align으로 해서
     * CSS를 덜 읽는 메일 앱(아웃룩)에서도 맞게 한다. 글자가 사진 옆으로 흐르는 배치(float)는 메일 앱마다 깨져서 쓰지 않는다.
     */
    static String photo(PhotoMark p) {
        String size = p.width() > 0 ? "width:" + p.width() + "%;" : "width:auto;";
        String img = "<img src=\"cid:photo-" + p.key() + "\" alt=\"\" style=\"display:inline-block;" + size + "max-width:100%;height:auto;"
                + "border:0;outline:none;text-decoration:none;vertical-align:bottom;border-radius:10px\">";
        if (p.link() != null) {
            img = "<a href=\"" + esc(p.link()) + "\" target=\"_blank\" style=\"text-decoration:none\">" + img + "</a>";
        }
        return "<div align=\"" + p.align() + "\" style=\"margin:4px 0 16px;text-align:" + p.align() + "\">" + img + "</div>";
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
                        + " 모양이 틀렸어요. [사진:키]에 왼쪽·가운데·오른쪽, 10~100%, https 주소 중 필요한 것만 띄어 써 주세요.");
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
