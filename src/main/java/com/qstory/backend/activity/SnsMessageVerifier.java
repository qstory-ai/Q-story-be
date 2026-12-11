package com.qstory.backend.activity;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Amazon SNS가 보낸 메시지인지 서명으로 확인한다. AWS 문서의 "Verifying the signatures of Amazon SNS messages" 절차를 따른다.
 *
 * <ul>
 *   <li>서명 인증서 주소(SigningCertURL)는 https이고 호스트가 sns.&lt;리전&gt;.amazonaws.com일 때만 받는다</li>
 *   <li>메시지 유형별로 정해진 키를 "키\n값\n" 으로 이어 붙인 문자열에 대해 서명을 검증한다</li>
 *   <li>SignatureVersion 1은 SHA1withRSA, 2는 SHA256withRSA</li>
 * </ul>
 * 인증서는 주소별로 메모리에 담아 두고 다시 받지 않는다.
 */
@Component
public class SnsMessageVerifier {
    /** 인증서 주소에서 공개 키를 꺼낸다. 테스트는 직접 만든 키를 돌려준다. */
    interface CertificateSource {
        PublicKey publicKey(URI url) throws Exception;
    }

    private static final Pattern SNS_HOST = Pattern.compile("^sns\\.[a-z0-9-]+\\.amazonaws\\.com$");
    private static final List<String> NOTIFICATION_KEYS = List.of("Message", "MessageId", "Subject", "Timestamp", "TopicArn", "Type");
    private static final List<String> SUBSCRIPTION_KEYS = List.of("Message", "MessageId", "SubscribeURL", "Timestamp", "Token", "TopicArn", "Type");

    private final CertificateSource certificates;

    public SnsMessageVerifier() {
        this(new HttpCertificateSource());
    }

    SnsMessageVerifier(CertificateSource certificates) {
        this.certificates = certificates;
    }

    public boolean verify(JsonNode message) {
        String certUrl = text(message, "SigningCertURL");
        String signature = text(message, "Signature");
        String version = text(message, "SignatureVersion");
        if (certUrl == null || signature == null || !trustedSnsUrl(certUrl)) return false;
        String algorithm = "1".equals(version) ? "SHA1withRSA" : "2".equals(version) ? "SHA256withRSA" : null;
        if (algorithm == null) return false;
        String canonical = canonical(message);
        if (canonical == null) return false;
        try {
            Signature verifier = Signature.getInstance(algorithm);
            verifier.initVerify(certificates.publicKey(URI.create(certUrl)));
            verifier.update(canonical.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(Base64.getDecoder().decode(signature));
        } catch (Exception error) {
            return false;
        }
    }

    /** 서명 대상 문자열. 알 수 없는 유형이면 null. Subject는 있을 때만 넣는다. */
    static String canonical(JsonNode message) {
        String type = text(message, "Type");
        List<String> keys = "Notification".equals(type) ? NOTIFICATION_KEYS
                : "SubscriptionConfirmation".equals(type) || "UnsubscribeConfirmation".equals(type) ? SUBSCRIPTION_KEYS : null;
        if (keys == null) return null;
        StringBuilder out = new StringBuilder();
        for (String key : keys) {
            String value = text(message, key);
            if (value == null) {
                if ("Subject".equals(key)) continue;
                return null;
            }
            out.append(key).append('\n').append(value).append('\n');
        }
        return out.toString();
    }

    /** SNS가 준 주소(인증서, 구독 확인)가 정말 SNS 것인지. */
    static boolean trustedSnsUrl(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && SNS_HOST.matcher(uri.getHost().toLowerCase()).matches() && uri.getPort() == -1;
        } catch (IllegalArgumentException bad) {
            return false;
        }
    }

    static String text(JsonNode node, String key) {
        JsonNode value = node == null ? null : node.get(key);
        return value == null || value.isNull() ? null : value.asText();
    }

    static final class HttpCertificateSource implements CertificateSource {
        private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        private final Map<String, PublicKey> cache = new ConcurrentHashMap<>();

        @Override
        public PublicKey publicKey(URI url) throws Exception {
            PublicKey cached = cache.get(url.toString());
            if (cached != null) return cached;
            HttpResponse<byte[]> response = http.send(HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) throw new IllegalStateException("cert status " + response.statusCode());
            X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(response.body()));
            cert.checkValidity();
            PublicKey key = cert.getPublicKey();
            if (cache.size() < 32) cache.put(url.toString(), key);
            return key;
        }
    }
}
