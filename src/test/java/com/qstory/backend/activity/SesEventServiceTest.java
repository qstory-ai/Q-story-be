package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** SNS 서명과 주제를 확인하는지, 태그로 찾은 행만 BOUNCED·COMPLAINED로 바꾸는지. */
class SesEventServiceTest {
    private static final String TOPIC = "arn:aws:sns:ap-southeast-2:123456789012:ses-events";
    private static final String CERT_URL = "https://sns.ap-southeast-2.amazonaws.com/SimpleNotificationService-test.pem";
    private final ObjectMapper mapper = new ObjectMapper();
    private KeyPair keys;
    private ActivityReportMailRepository mails;
    private ActivityReportMail row;
    private final List<URI> called = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
        mails = mock(ActivityReportMailRepository.class);
        row = new ActivityReportMail();
        row.setId(UUID.randomUUID());
        row.setWorkId(UUID.randomUUID());
        row.setSessionId(UUID.randomUUID());
        row.setStatus(ActivityReportMail.Status.SENT);
        row.setCreatedAt(Instant.now());
        when(mails.findById(row.getId())).thenReturn(Optional.of(row));
    }

    private SesEventService service(String topic) {
        SnsMessageVerifier verifier = new SnsMessageVerifier(url -> keys.getPublic());
        return new SesEventService(mails, verifier, mapper, topic, url -> { called.add(url); return 200; });
    }

    private String signed(ObjectNode message, String version) throws Exception {
        message.put("SignatureVersion", version);
        message.put("SigningCertURL", CERT_URL);
        Signature signer = Signature.getInstance("1".equals(version) ? "SHA1withRSA" : "SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(SnsMessageVerifier.canonical(message).getBytes(StandardCharsets.UTF_8));
        message.put("Signature", Base64.getEncoder().encodeToString(signer.sign()));
        return mapper.writeValueAsString(message);
    }

    private ObjectNode notification(String sesEvent) {
        ObjectNode message = mapper.createObjectNode();
        message.put("Type", "Notification");
        message.put("MessageId", UUID.randomUUID().toString());
        message.put("TopicArn", TOPIC);
        message.put("Message", sesEvent);
        message.put("Timestamp", "2026-12-12T01:00:00.000Z");
        return message;
    }

    private String bounce(String bounceType, UUID tag) {
        return """
            {"eventType":"Bounce","bounce":{"bounceType":"%s","bounceSubType":"General",
             "bouncedRecipients":[{"emailAddress":"parent@example.com"}]},
             "mail":{"messageId":"m-1","tags":{"report_mail_id":["%s"]}}}""".formatted(bounceType, tag);
    }

    @Test
    void permanentBounceMarksRowBounced() throws Exception {
        var result = service(TOPIC).handle(signed(notification(bounce("Permanent", row.getId())), "2"));
        assertThat(result).isEqualTo(SesEventService.Result.APPLIED);
        assertThat(row.getStatus()).isEqualTo(ActivityReportMail.Status.BOUNCED);
        assertThat(row.getReason()).isEqualTo("bounce:Permanent/General");
        verify(mails).save(row);
    }

    @Test
    void complaintMarksRowComplainedWithSignatureVersion1() throws Exception {
        String event = """
            {"eventType":"Complaint","complaint":{"complaintFeedbackType":"abuse"},
             "mail":{"tags":{"report_mail_id":["%s"]}}}""".formatted(row.getId());
        var result = service(TOPIC).handle(signed(notification(event), "1"));
        assertThat(result).isEqualTo(SesEventService.Result.APPLIED);
        assertThat(row.getStatus()).isEqualTo(ActivityReportMail.Status.COMPLAINED);
        assertThat(row.getReason()).isEqualTo("complaint:abuse");
    }

    @Test
    void transientBounceKeepsSent() throws Exception {
        var result = service(TOPIC).handle(signed(notification(bounce("Transient", row.getId())), "2"));
        assertThat(result).isEqualTo(SesEventService.Result.IGNORED);
        assertThat(row.getStatus()).isEqualTo(ActivityReportMail.Status.SENT);
        verify(mails, never()).save(any());
    }

    @Test
    void tamperedMessageIsRejected() throws Exception {
        ObjectNode message = mapper.readValue(signed(notification(bounce("Permanent", row.getId())), "2"), ObjectNode.class);
        message.put("Message", bounce("Permanent", UUID.randomUUID()));
        assertThat(service(TOPIC).handle(mapper.writeValueAsString(message))).isEqualTo(SesEventService.Result.REJECTED);
        verify(mails, never()).save(any());
    }

    @Test
    void otherTopicIsRejected() throws Exception {
        ObjectNode message = notification(bounce("Permanent", row.getId()));
        message.put("TopicArn", "arn:aws:sns:ap-southeast-2:999999999999:other");
        assertThat(service(TOPIC).handle(signed(message, "2"))).isEqualTo(SesEventService.Result.REJECTED);
    }

    @Test
    void certificateOutsideSnsIsRejected() throws Exception {
        ObjectNode message = mapper.readValue(signed(notification(bounce("Permanent", row.getId())), "2"), ObjectNode.class);
        message.put("SigningCertURL", "https://evil.example.com/sns.pem");
        assertThat(service(TOPIC).handle(mapper.writeValueAsString(message))).isEqualTo(SesEventService.Result.REJECTED);
    }

    @Test
    void disabledWithoutTopic() {
        assertThat(service("").handle("{}")).isEqualTo(SesEventService.Result.DISABLED);
    }

    @Test
    void subscriptionConfirmationCallsSubscribeUrl() throws Exception {
        ObjectNode message = mapper.createObjectNode();
        message.put("Type", "SubscriptionConfirmation");
        message.put("MessageId", "id-1");
        message.put("Token", "token-1");
        message.put("TopicArn", TOPIC);
        message.put("Message", "You have chosen to subscribe");
        message.put("SubscribeURL", "https://sns.ap-southeast-2.amazonaws.com/?Action=ConfirmSubscription&Token=token-1");
        message.put("Timestamp", "2026-12-12T01:00:00.000Z");
        assertThat(service(TOPIC).handle(signed(message, "2"))).isEqualTo(SesEventService.Result.CONFIRMED);
        assertThat(called).hasSize(1);
        assertThat(called.get(0).getHost()).isEqualTo("sns.ap-southeast-2.amazonaws.com");
    }

    @Test
    void eventWithoutTagIsIgnored() throws Exception {
        String event = "{\"eventType\":\"Bounce\",\"bounce\":{\"bounceType\":\"Permanent\"},\"mail\":{}}";
        assertThat(service(TOPIC).handle(signed(notification(event), "2"))).isEqualTo(SesEventService.Result.IGNORED);
        verify(mails, never()).save(any());
    }

    @Test
    void trustedSnsUrlChecksSchemeAndHost() {
        assertThat(SnsMessageVerifier.trustedSnsUrl(CERT_URL)).isTrue();
        assertThat(SnsMessageVerifier.trustedSnsUrl("http://sns.ap-southeast-2.amazonaws.com/a.pem")).isFalse();
        assertThat(SnsMessageVerifier.trustedSnsUrl("https://sns.ap-southeast-2.amazonaws.com.evil.com/a.pem")).isFalse();
        assertThat(SnsMessageVerifier.trustedSnsUrl("https://sns.ap-southeast-2.amazonaws.com:8443/a.pem")).isFalse();
    }
}
