package com.qstory.backend.adminmail;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 가입 안내 메일 이미지(src/main/resources/mail/welcome). 피그마 MAIL-01(2854:1217)에서 뽑은 파일이고, 메일에 cid:welcome-{이름}으로 붙는다.
 * 겹친 장식(머리, 물결, 카드 윗부분 등)은 시안 좌표대로 다시 그려 화면 2배 크기로 캡처했다. 폭 640px 메일 기준이다(MAIL-02 3164:9545).
 * 처음 쓸 때 한 번 읽어 메모리에 둔다(모두 합쳐 720KB 정도). 메일마다 실제로 쓴 그림만 붙는다.
 */
public final class WelcomeMailImages {

    private static final Map<String, String> FILES = Map.ofEntries(
            Map.entry("hero", "header.jpg"), Map.entry("greeting", "greeting.jpg"),
            Map.entry("wave-yellow", "wave-yellow.png"), Map.entry("wave-sky", "wave-sky.png"), Map.entry("wave-white", "wave-white.png"),
            Map.entry("openbook", "openbook.png"), Map.entry("book-tail", "book-tail.png"),
            Map.entry("book-edge", "book-edge.png"), Map.entry("library-books", "library-books.jpg"),
            Map.entry("report-chat", "report-chat.jpg"), Map.entry("mom", "mom.png"),
            Map.entry("thumb-robot", "thumb-robot.jpg"), Map.entry("thumb-reporter", "thumb-reporter.jpg"),
            Map.entry("thumb-author", "thumb-author.jpg"), Map.entry("playroom", "playroom.jpg"),
            Map.entry("winter-photo", "winter-photo.png"), Map.entry("week-top", "week-top.png"),
            Map.entry("week-flake", "week-flake.png"), Map.entry("week-trees", "week-trees.png"),
            Map.entry("ticket-notch", "ticket-notch.png"), Map.entry("ticket-flake-white-l", "ticket-flake-white-l.png"),
            Map.entry("ticket-flake-white-r", "ticket-flake-white-r.png"), Map.entry("price-arrow", "price-arrow.png"),
            Map.entry("wave-night", "wave-night.png"), Map.entry("footer-logo", "footer-logo.png"));

    private static volatile Map<String, AdminMailSender.Image> loaded;

    private WelcomeMailImages() {}

    /** 렌더러가 쓴 이미지들을 cid 이름과 함께 돌려준다. */
    public static Map<String, AdminMailSender.Image> inline(List<String> ids) {
        Map<String, AdminMailSender.Image> all = all();
        Map<String, AdminMailSender.Image> out = new LinkedHashMap<>();
        for (String id : ids) out.put("welcome-" + id, all.get(id));
        return out;
    }

    /** 관리자 미리보기용 - cid 주소를 data URL로 바꿔 브라우저에서 그대로 보이게 한다. */
    public static String withDataUrls(String html, List<String> ids) {
        String out = html;
        for (Map.Entry<String, AdminMailSender.Image> e : inline(ids).entrySet()) {
            AdminMailSender.Image img = e.getValue();
            out = out.replace("cid:" + e.getKey(),
                    "data:" + img.contentType() + ";base64," + Base64.getEncoder().encodeToString(img.bytes()));
        }
        return out;
    }

    static Map<String, AdminMailSender.Image> all() {
        Map<String, AdminMailSender.Image> m = loaded;
        if (m != null) return m;
        synchronized (WelcomeMailImages.class) {
            if (loaded == null) {
                Map<String, AdminMailSender.Image> read = new LinkedHashMap<>();
                FILES.forEach((id, file) -> read.put(id, read(file)));
                loaded = Map.copyOf(read);
            }
            return loaded;
        }
    }

    private static AdminMailSender.Image read(String file) {
        try (InputStream in = WelcomeMailImages.class.getResourceAsStream("/mail/welcome/" + file)) {
            if (in == null) throw new IllegalStateException("missing mail image " + file);
            return new AdminMailSender.Image(in.readAllBytes(), file.endsWith(".png") ? "image/png" : "image/jpeg");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
