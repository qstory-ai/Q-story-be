package com.qstory.backend.mailoptout;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 로그인 없이 쓰는 서명한 열쇠(2027-01-01). 메일 맨 아래 수신 거부 링크와 비회원 신청 조회 뒤 취소·메일 끄기에 쓴다.
 *
 * <p>열쇠는 "용도|대상 id|만료 초" 글자를 HMAC-SHA256으로 서명한 것이다. 용도가 다르면 같은 id여도 통하지 않는다
 * (수신 거부 링크로 신청을 취소할 수 없다). 서명 키는 로그인 토큰 비밀값(QSTORY_JWT_SECRET)에서 용도 글자로 한 번 더 뽑아 쓴다.
 * 그래서 새 환경 변수가 필요 없고, 로그인 토큰과 서로 바꿔 쓸 수도 없다. 비밀값이 비어 있으면 열쇠를 만들지 않는다.
 * 이때 메일 링크는 예전처럼 사전 신청 내역 화면(/winter?view=me)으로 가고, 들어온 열쇠는 모두 거절한다.
 */
@Component
public class MailOptOut {

    /** 용도. code는 열쇠 안에 들어가는 한 글자, ttl은 열쇠를 쓸 수 있는 시간이다. */
    public enum Purpose {
        /** 비회원이 이메일 인증으로 신청 내역을 찾은 뒤 그 신청을 취소하거나 메일을 끄는 열쇠. */
        GUEST_PREREG("g", Duration.ofMinutes(30)),
        /** 할인 구매 안내 메일의 수신 거부 링크. 그 신청의 구매 안내 메일만 끈다. */
        PREREG_MAIL("p", Duration.ofDays(400)),
        /** 마케팅 수신 동의 회원에게 보낸 홍보 메일의 수신 거부 링크. 그 계정의 마케팅 수신을 끈다. */
        MARKETING("m", Duration.ofDays(400));

        final String code;
        final Duration ttl;

        Purpose(String code, Duration ttl) {
            this.code = code;
            this.ttl = ttl;
        }

        public Duration ttl() {
            return ttl;
        }

        static Purpose byCode(String code) {
            for (Purpose p : values()) if (p.code.equals(code)) return p;
            return null;
        }
    }

    /** 열쇠를 풀어 본 결과. */
    public record Claim(Purpose purpose, UUID id) {}

    static final String PATH = "/mail/unsubscribe?t=";
    static final String FALLBACK_PATH = "/winter?view=me";

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private final byte[] key;
    private final String webBaseUrl;
    private final Clock clock;

    @Autowired
    public MailOptOut(@Value("${qstory.auth.jwt-secret:}") String secret,
            @Value("${QSTORY_WEB_BASE_URL:https://demo.qstory.ai.kr}") String webBaseUrl) {
        this(secret, webBaseUrl, Clock.systemUTC());
    }

    public MailOptOut(String secret, String webBaseUrl, Clock clock) {
        this.key = secret == null || secret.isBlank() ? null : derive(secret.trim());
        String base = webBaseUrl == null ? "" : webBaseUrl.trim();
        this.webBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.clock = clock;
    }

    public boolean enabled() {
        return key != null;
    }

    /** 열쇠를 만든다. 비밀값이 없거나 id가 없으면 null. */
    public String sign(Purpose purpose, UUID id) {
        if (key == null || id == null) return null;
        long exp = clock.instant().plus(purpose.ttl).getEpochSecond();
        String payload = purpose.code + "|" + id + "|" + exp;
        byte[] body = payload.getBytes(StandardCharsets.UTF_8);
        return B64.encodeToString(body) + "." + B64.encodeToString(mac(body));
    }

    /** 열쇠를 푼다. 서명이 틀리거나, 용도가 다르거나, 시간이 지났으면 빈 값이다. */
    public Optional<UUID> verify(String token, Purpose expected) {
        return read(token).filter(c -> c.purpose() == expected).map(Claim::id);
    }

    /** 용도를 가리지 않고 푼다(수신 거부 화면은 어느 메일에서 왔는지 모른다). */
    public Optional<Claim> read(String token) {
        if (key == null || token == null) return Optional.empty();
        String t = token.trim();
        int dot = t.indexOf('.');
        if (dot <= 0 || dot == t.length() - 1 || t.length() > 512) return Optional.empty();
        try {
            byte[] body = B64D.decode(t.substring(0, dot));
            byte[] sig = B64D.decode(t.substring(dot + 1));
            if (!MessageDigest.isEqual(sig, mac(body))) return Optional.empty();
            String[] parts = new String(body, StandardCharsets.UTF_8).split("\\|");
            if (parts.length != 3) return Optional.empty();
            Purpose purpose = Purpose.byCode(parts[0]);
            if (purpose == null) return Optional.empty();
            if (clock.instant().getEpochSecond() > Long.parseLong(parts[2])) return Optional.empty();
            return Optional.of(new Claim(purpose, UUID.fromString(parts[1])));
        } catch (IllegalArgumentException bad) {
            return Optional.empty();
        }
    }

    /** 메일 맨 아래 수신 거부 주소. 열쇠를 만들 수 없으면 예전 주소(사전 신청 내역)로 간다. */
    public String unsubscribeUrl(Purpose purpose, UUID id) {
        String token = sign(purpose, id);
        return token == null ? fallbackUrl() : webBaseUrl + PATH + token;
    }

    /** 열쇠 없이 쓰는 예전 주소. 관리자 미리보기·시험 메일에도 쓴다. */
    public String fallbackUrl() {
        return webBaseUrl + FALLBACK_PATH;
    }

    private byte[] mac(byte[] body) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            return m.doFinal(body);
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    /** 로그인 토큰 비밀값을 그대로 쓰지 않고 이 용도 전용 키를 뽑는다. */
    private static byte[] derive(String secret) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return m.doFinal("qstory-mail-optout-v1".getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }
}
