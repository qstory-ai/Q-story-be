package com.qstory.backend.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * SES 이벤트(반송·수신 거부)를 SNS로 받아 activity_report_mail에 남긴다.
 *
 * <p>흐름: 리포트 알림 메일을 보낼 때 X-SES-CONFIGURATION-SET과 X-SES-MESSAGE-TAGS(report_mail_id=행 id)를 붙인다
 * (ActivityReportMailService). SES 구성 세트의 이벤트 대상이 SNS 주제로 보내고, SNS가 이 서버의
 * POST /v1/webhooks/ses-events 를 부른다. 여기서 서명과 주제를 확인하고 태그로 행을 찾아 상태를 바꾼다.
 *
 * <ul>
 *   <li>영구 반송(Permanent): BOUNCED. 일시 반송(Transient)은 SES가 다시 시도하므로 상태를 두고 로그만 남긴다</li>
 *   <li>수신 거부(Complaint, 스팸 신고): COMPLAINED</li>
 *   <li>같은 주소로 다시 보내지 않는 일은 SES 계정 수준 금지 목록(Bounce and complaints)이 맡는다</li>
 * </ul>
 * SES_EVENTS_TOPIC_ARN이 비어 있으면 기능이 꺼진다. 이벤트에 받는 주소가 들어 있지만 로그와 DB 어디에도 남기지 않는다.
 */
@Service
public class SesEventService {
    private static final Logger log = LoggerFactory.getLogger(SesEventService.class);
    /** X-SES-MESSAGE-TAGS의 태그 이름. 값은 activity_report_mail.id. */
    public static final String MAIL_TAG = "report_mail_id";

    public enum Result { DISABLED, REJECTED, CONFIRMED, APPLIED, IGNORED }

    /** 구독 확인 주소를 부른다. 테스트는 부른 주소만 기록한다. */
    interface UrlCaller {
        int get(URI url) throws Exception;
    }

    private final ActivityReportMailRepository mails;
    private final SnsMessageVerifier verifier;
    private final ObjectMapper mapper;
    private final String topicArn;
    private final UrlCaller caller;

    @Autowired
    public SesEventService(ActivityReportMailRepository mails, SnsMessageVerifier verifier, ObjectMapper mapper,
            @Value("${SES_EVENTS_TOPIC_ARN:}") String topicArn) {
        this(mails, verifier, mapper, topicArn, httpCaller());
    }

    SesEventService(ActivityReportMailRepository mails, SnsMessageVerifier verifier, ObjectMapper mapper, String topicArn,
            UrlCaller caller) {
        this.mails = mails;
        this.verifier = verifier;
        this.mapper = mapper;
        this.topicArn = topicArn == null ? "" : topicArn.trim();
        this.caller = caller;
    }

    public boolean enabled() {
        return !topicArn.isEmpty();
    }

    public Result handle(String body) {
        if (!enabled()) return Result.DISABLED;
        JsonNode message;
        try {
            message = mapper.readTree(body);
        } catch (Exception bad) {
            return Result.REJECTED;
        }
        if (message == null || !topicArn.equals(SnsMessageVerifier.text(message, "TopicArn")) || !verifier.verify(message)) {
            log.warn("ses-event.rejected type={}", SnsMessageVerifier.text(message, "Type"));
            return Result.REJECTED;
        }
        String type = SnsMessageVerifier.text(message, "Type");
        if ("SubscriptionConfirmation".equals(type)) return confirm(SnsMessageVerifier.text(message, "SubscribeURL"));
        if ("Notification".equals(type)) return apply(SnsMessageVerifier.text(message, "Message"));
        return Result.IGNORED;
    }

    private Result confirm(String subscribeUrl) {
        if (subscribeUrl == null || !SnsMessageVerifier.trustedSnsUrl(subscribeUrl)) return Result.REJECTED;
        try {
            int status = caller.get(URI.create(subscribeUrl));
            log.info("ses-event.subscription-confirmed status={}", status);
            return status / 100 == 2 ? Result.CONFIRMED : Result.REJECTED;
        } catch (Exception error) {
            log.warn("ses-event.subscription-failed reason={}", error.toString());
            return Result.REJECTED;
        }
    }

    /** SES 이벤트 본문. 구성 세트 이벤트는 eventType, 자격 증명 알림은 notificationType을 쓴다. */
    Result apply(String eventJson) {
        JsonNode event;
        try {
            event = mapper.readTree(eventJson == null ? "" : eventJson);
        } catch (Exception bad) {
            return Result.IGNORED;
        }
        if (event == null) return Result.IGNORED;
        String kind = SnsMessageVerifier.text(event, "eventType");
        if (kind == null) kind = SnsMessageVerifier.text(event, "notificationType");
        UUID mailId = mailId(event);
        if (mailId == null) {
            log.info("ses-event.ignored kind={} reason=no-tag", kind);
            return Result.IGNORED;
        }
        var row = mails.findById(mailId).orElse(null);
        if (row == null) {
            log.info("ses-event.ignored kind={} reason=no-row", kind);
            return Result.IGNORED;
        }
        if ("Bounce".equals(kind)) {
            JsonNode bounce = event.path("bounce");
            String bounceType = SnsMessageVerifier.text(bounce, "bounceType");
            String reason = limit("bounce:" + bounceType + "/" + SnsMessageVerifier.text(bounce, "bounceSubType"));
            if (!"Permanent".equals(bounceType)) {
                log.info("ses-event.transient-bounce mailId={} reason={}", mailId, reason);
                return Result.IGNORED;
            }
            if (row.getStatus() == ActivityReportMail.Status.COMPLAINED) return Result.IGNORED;
            return save(row, ActivityReportMail.Status.BOUNCED, reason);
        }
        if ("Complaint".equals(kind)) {
            String feedback = SnsMessageVerifier.text(event.path("complaint"), "complaintFeedbackType");
            return save(row, ActivityReportMail.Status.COMPLAINED, limit(feedback == null ? "complaint" : "complaint:" + feedback));
        }
        return Result.IGNORED;
    }

    private Result save(ActivityReportMail row, ActivityReportMail.Status status, String reason) {
        row.setStatus(status);
        row.setReason(reason);
        mails.save(row);
        log.info("ses-event.applied mailId={} status={} reason={}", row.getId(), status, reason);
        return Result.APPLIED;
    }

    private static UUID mailId(JsonNode event) {
        JsonNode values = event.path("mail").path("tags").path(MAIL_TAG);
        if (!values.isArray() || values.isEmpty()) return null;
        try {
            return UUID.fromString(values.get(0).asText());
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    private static String limit(String value) {
        return value.length() > 120 ? value.substring(0, 120) : value;
    }

    private static UrlCaller httpCaller() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        return url -> http.send(HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
