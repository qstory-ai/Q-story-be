package com.qstory.backend.adminmail;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 가입 안내 메일 이미지(src/main/resources/mail/welcome). 노션 시안에서 잘라 낸 파일이고, 메일에 cid:welcome-{이름}으로 붙는다.
 * 처음 쓸 때 한 번 읽어 메모리에 둔다(모두 합쳐 200KB 정도).
 */
public final class WelcomeMailImages {

    private static final Map<String, String> FILES = Map.of(
            "logo", "logo.png", "hero", "hero.jpg", "icon-books", "icon-books.png", "icon-talk", "icon-talk.png",
            "icon-palette", "icon-palette.png", "report", "report.png", "thumb-robot", "thumb-robot.jpg",
            "thumb-reporter", "thumb-reporter.jpg", "thumb-author", "thumb-author.jpg", "snow", "snow.png");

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
