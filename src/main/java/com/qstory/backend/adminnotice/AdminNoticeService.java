package com.qstory.backend.adminnotice;

import com.qstory.backend.adminmail.MailAudience;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.push.service.FcmClient;
import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 관리자 화면에서 고객 계정에 앱 알림 보내기. 한 사람마다 NotificationPublisher로 벨 알림을 남기고,
 * 기기 토큰이 있는 계정은 커밋 뒤 FCM 푸시도 받는다(안드로이드, 아이패드 앱, 웹 PWA).
 *
 * <p>회원 메일과 같은 규칙을 따른다.
 * <ul>
 *   <li>관리자만 부를 수 있다(QaAccessService.requireManager).
 *   <li>MARKETING은 제목 앞에 (광고)를, 본문 끝에 수신 거부 방법을 붙인다. 밤 9시부터 아침 8시(한국 시간)에는 보내지 않는다.
 *   <li>화면에서 본 받는 사람 수(confirmCount)가 지금 수와 같아야 시작한다.
 * </ul>
 * 보내기는 전용 풀(adminNoticeExecutor)에서 한 사람씩 0.05초 간격으로 돈다. 푸시 풀(pushExecutor) 대기열이 넘치지 않게 하려는 것이다.
 */
@Service
public class AdminNoticeService {

    public static final String KIND = "admin-notice";
    static final int MAX_TITLE = 60;
    static final int MAX_BODY = 300;
    static final String AD_PREFIX = "(광고) ";
    static final String AD_FOOTER = "\n수신 거부: 마이페이지 > 설정에서 끌 수 있어요.";
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalTime QUIET_FROM = LocalTime.of(21, 0);
    static final LocalTime QUIET_UNTIL = LocalTime.of(8, 0);
    private static final long SEND_INTERVAL_MS = 50;
    private static final Logger log = LoggerFactory.getLogger(AdminNoticeService.class);

    public record LinkOption(String key, String label) {}

    /** pushEnabled: 서버에 FCM 설정이 있는지. adQuietNow: 지금이 광고 알림을 못 보내는 시간인지. */
    public record Audience(int marketing, int all, int marketingPush, int allPush, boolean pushEnabled,
            boolean adQuietNow, List<LinkOption> links) {}

    public record Started(UUID id, int recipientCount) {}

    /** devices: 내 계정에 등록된 기기 수. 0이면 벨 알림만 남고 푸시는 가지 않는다. */
    public record TestResult(int devices, boolean pushEnabled) {}

    private final QaAccessService access;
    private final AdminNoticeRepository repository;
    private final NotificationPublisher publisher;
    private final FcmClient fcm;
    private final Executor executor;
    private final Clock clock;

    @Autowired
    public AdminNoticeService(QaAccessService access, AdminNoticeRepository repository, NotificationPublisher publisher,
            FcmClient fcm, @Qualifier("adminNoticeExecutor") Executor executor) {
        this(access, repository, publisher, fcm, executor, Clock.systemUTC());
    }

    AdminNoticeService(QaAccessService access, AdminNoticeRepository repository, NotificationPublisher publisher,
            FcmClient fcm, Executor executor, Clock clock) {
        this.access = access;
        this.repository = repository;
        this.publisher = publisher;
        this.fcm = fcm;
        this.executor = executor;
        this.clock = clock;
    }

    public Audience audience() {
        access.requireManager();
        List<LinkOption> links = Arrays.stream(NoticeLink.values()).map(l -> new LinkOption(l.name(), l.label())).toList();
        return new Audience(repository.recipients(MailAudience.MARKETING).size(), repository.recipients(MailAudience.ALL).size(),
                repository.pushReachable(MailAudience.MARKETING), repository.pushReachable(MailAudience.ALL),
                fcm.enabled(), adQuietNow(), links);
    }

    /** 지금 쓰는 알림을 관리자 본인 계정에 한 건 보낸다. 광고 시간 제한은 받지 않는다(본인에게만 가므로). */
    public TestResult sendTest(String title, String body, MailAudience audience, NoticeLink link) {
        AppUser manager = access.requireManager();
        validate(title, body);
        rejectMailOnly(audience);
        MailAudience a = audience == null ? MailAudience.ALL : audience;
        NoticeLink l = link == null ? NoticeLink.NONE : link;
        publisher.publish(manager.getId(), KIND, renderTitle(a, title), renderBody(a, body), l.pathFor(manager.getRole()), null);
        return new TestResult(repository.activeDevices(manager.getId()), fcm.enabled());
    }

    public Started startCampaign(String title, String body, MailAudience audience, NoticeLink link, Integer confirmCount) {
        AppUser manager = access.requireManager();
        validate(title, body);
        if (audience == null) throw invalid("받는 사람을 골라 주세요.");
        rejectMailOnly(audience);
        NoticeLink l = link == null ? NoticeLink.NONE : link;
        if (audience == MailAudience.MARKETING && adQuietNow()) {
            throw conflict("밤 9시부터 아침 8시까지는 광고 알림을 보낼 수 없어요. 아침 8시 뒤에 보내 주세요.");
        }
        if (repository.sendingInProgress()) throw conflict("보내는 중인 알림이 있어요. 끝난 뒤 다시 보내 주세요.");
        List<AdminNoticeRepository.Recipient> recipients = repository.recipients(audience);
        if (recipients.isEmpty()) throw invalid("받을 사람이 없어요.");
        if (confirmCount == null || confirmCount != recipients.size()) {
            throw conflict("받는 사람 수가 바뀌었어요. 지금 " + recipients.size() + "명이에요. 확인하고 다시 보내 주세요.");
        }
        int pushTargets = repository.pushReachable(audience);
        UUID id = repository.createCampaign(audience, title.trim(), body.trim(), l, recipients.size(), pushTargets, manager.getId());
        String finalTitle = renderTitle(audience, title);
        String finalBody = renderBody(audience, body);
        try {
            executor.execute(() -> sendAll(id, finalTitle, finalBody, l, recipients));
        } catch (RejectedExecutionException e) {
            repository.finish(id, 0, recipients.size());
            throw conflict("지금은 보낼 수 없어요. 잠시 뒤 다시 시도해 주세요.");
        }
        log.info("admin-notice.campaign-started id={} audience={} recipients={} pushTargets={}",
                id, audience, recipients.size(), pushTargets);
        return new Started(id, recipients.size());
    }

    /** 사람마다 따로 커밋한다. 한 사람이 실패해도 나머지는 계속 간다. dedup 키가 같아 같은 캠페인이 두 번 남지 않는다. */
    void sendAll(UUID id, String title, String body, NoticeLink link, List<AdminNoticeRepository.Recipient> recipients) {
        String dedupKey = KIND + ":" + id;
        int stored = 0;
        int failed = 0;
        for (AdminNoticeRepository.Recipient r : recipients) {
            try {
                publisher.publish(r.userId(), KIND, title, body, link.pathFor(r.role()), dedupKey);
                stored++;
            } catch (RuntimeException e) {
                failed++;
                log.warn("admin-notice.publish-failed id={} error={}", id, e.getClass().getSimpleName());
            }
            if ((stored + failed) % 20 == 0) repository.progress(id, stored, failed);
            try {
                Thread.sleep(SEND_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        repository.finish(id, stored, failed + (recipients.size() - stored - failed));
        log.info("admin-notice.campaign-done id={} stored={} failed={}", id, stored, failed);
    }

    public List<AdminNoticeRepository.Campaign> campaigns() {
        access.requireManager();
        return repository.campaigns(30);
    }

    boolean adQuietNow() {
        LocalTime now = LocalTime.now(clock.withZone(KST));
        return !now.isBefore(QUIET_FROM) || now.isBefore(QUIET_UNTIL);
    }

    static String renderTitle(MailAudience audience, String title) {
        return audience == MailAudience.MARKETING ? AD_PREFIX + title.trim() : title.trim();
    }

    static String renderBody(MailAudience audience, String body) {
        return audience == MailAudience.MARKETING ? body.trim() + AD_FOOTER : body.trim();
    }

    static void validate(String title, String body) {
        if (title == null || title.isBlank()) throw invalid("제목을 써 주세요.");
        if (title.contains("\n") || title.contains("\r")) throw invalid("제목은 한 줄로 써 주세요.");
        if (title.trim().length() > MAX_TITLE) throw invalid("제목은 " + MAX_TITLE + "자까지 쓸 수 있어요.");
        if (body == null || body.isBlank()) throw invalid("내용을 써 주세요.");
        if (body.trim().length() > MAX_BODY) throw invalid("내용은 " + MAX_BODY + "자까지 쓸 수 있어요.");
    }

    /** 사전신청 관련 받는 사람(구매 안내, 오픈 안내)은 메일 전용이다. 알림에서 받으면 전체 회원으로 퍼지므로 막는다. */
    private static void rejectMailOnly(MailAudience audience) {
        if (audience == MailAudience.WINTER_PREREG_PURCHASE || audience == MailAudience.MARKETING_NOT_PREREG) {
            throw invalid("사전 신청 관련 받는 사람에게는 알림을 보낼 수 없어요. 메일로 보내 주세요.");
        }
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }

    private static ApiException conflict(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message, 409);
    }
}
