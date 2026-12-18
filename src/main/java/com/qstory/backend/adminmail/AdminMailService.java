package com.qstory.backend.adminmail;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.QaAccessService;
import java.io.IOException;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 관리자 화면의 회원 메일. 가입 안내 메일 틀 저장·켜기와, 홍보·안내 메일을 한 번에 보내기를 맡는다.
 *
 * <p>모든 관리자 기능은 QaAccessService.requireManager()로 막는다(STAFF 또는 승인된 계정 관리자).
 * 한 번에 보내기는 화면에서 본 받는 사람 수(confirmCount)가 지금 수와 같아야 시작한다. 실수로 다른 대상에게 보내는 일을 막는다.
 * 보내기는 전용 풀(adminMailExecutor)에서 한 통씩 0.1초 간격으로 돈다. 받는 주소는 DB에도 로그에도 남기지 않는다.
 */
@Service
public class AdminMailService {

    public static final String WELCOME = "WELCOME";
    static final int MAX_SUBJECT = 120;
    static final int MAX_BODY = 10_000;
    static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;
    static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    private static final long SEND_INTERVAL_MS = 100;
    private static final Logger log = LoggerFactory.getLogger(AdminMailService.class);

    public record Audience(int marketing, int all, boolean mailEnabled) {}
    public record WelcomeTemplate(String subject, String body, boolean enabled, String imageDataUrl, Instant updatedAt) {}
    public record Started(UUID id, int recipientCount) {}
    public record TestResult(String sentTo) {}

    private final QaAccessService access;
    private final AdminMailRepository repository;
    private final AdminMailSender sender;
    private final Executor executor;

    public AdminMailService(QaAccessService access, AdminMailRepository repository, AdminMailSender sender,
            @Qualifier("adminMailExecutor") Executor executor) {
        this.access = access;
        this.repository = repository;
        this.sender = sender;
        this.executor = executor;
    }

    public Audience audience() {
        access.requireManager();
        return new Audience(repository.recipients(MailAudience.MARKETING).size(),
                repository.recipients(MailAudience.ALL).size(), sender.available());
    }

    /** 지금 쓰는 내용을 관리자 본인 메일로 한 통 보내 본다. 받는 주소는 가려서 돌려준다. */
    public TestResult sendTest(String subject, String body, MailAudience audience, MultipartFile image, boolean useWelcomeImage) {
        AppUser manager = access.requireManager();
        requireMail();
        validate(subject, body);
        String to = emailOf(manager);
        if (to == null) throw invalid("내 계정에 이메일이 없어 시험 메일을 보낼 수 없어요.");
        AdminMailSender.Image attached = image(image);
        if (attached == null && useWelcomeImage) attached = welcomeImage();
        try {
            sender.send(to, AdminMailRenderer.render(audience == null ? MailAudience.ALL : audience, subject, body,
                    manager.getDisplayName(), attached != null), attached);
        } catch (Exception e) {
            log.warn("admin-mail.test-failed error={}", e.getClass().getSimpleName());
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "메일을 보내지 못했어요. 잠시 뒤 다시 시도해 주세요.", 502);
        }
        return new TestResult(mask(to));
    }

    public Started startCampaign(String subject, String body, MailAudience audience, MultipartFile image, Integer confirmCount) {
        AppUser manager = access.requireManager();
        requireMail();
        validate(subject, body);
        if (audience == null) throw invalid("받는 사람을 골라 주세요.");
        AdminMailSender.Image attached = image(image);
        if (repository.sendingInProgress()) throw conflict("보내는 중인 메일이 있어요. 끝난 뒤 다시 보내 주세요.");
        List<AdminMailRepository.Recipient> recipients = repository.recipients(audience);
        if (recipients.isEmpty()) throw invalid("받을 사람이 없어요.");
        if (confirmCount == null || confirmCount != recipients.size()) {
            throw conflict("받는 사람 수가 바뀌었어요. 지금 " + recipients.size() + "명이에요. 확인하고 다시 보내 주세요.");
        }
        UUID id = repository.createCampaign(audience, subject.trim(), body, attached != null, recipients.size(), manager.getId());
        try {
            executor.execute(() -> sendAll(id, audience, subject, body, attached, recipients));
        } catch (RejectedExecutionException e) {
            repository.finish(id, 0, recipients.size());
            throw conflict("지금은 보낼 수 없어요. 잠시 뒤 다시 시도해 주세요.");
        }
        log.info("admin-mail.campaign-started id={} audience={} recipients={}", id, audience, recipients.size());
        return new Started(id, recipients.size());
    }

    void sendAll(UUID id, MailAudience audience, String subject, String body, AdminMailSender.Image image,
            List<AdminMailRepository.Recipient> recipients) {
        int sent = 0;
        int failed = 0;
        for (AdminMailRepository.Recipient r : recipients) {
            try {
                sender.send(r.email(), AdminMailRenderer.render(audience, subject, body, r.name(), image != null), image);
                sent++;
            } catch (Exception e) {
                failed++;
                log.warn("admin-mail.campaign-send-failed id={} error={}", id, e.getClass().getSimpleName());
            }
            if ((sent + failed) % 20 == 0) repository.progress(id, sent, failed);
            try {
                Thread.sleep(SEND_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        repository.finish(id, sent, failed + (recipients.size() - sent - failed));
        log.info("admin-mail.campaign-done id={} sent={} failed={}", id, sent, failed);
    }

    public List<AdminMailRepository.Campaign> campaigns() {
        access.requireManager();
        return repository.recentCampaigns(20);
    }

    public WelcomeTemplate welcome() {
        access.requireManager();
        return repository.template(WELCOME).map(AdminMailService::view).orElse(new WelcomeTemplate("", "", false, null, null));
    }

    public WelcomeTemplate saveWelcome(String subject, String body, boolean enabled, MultipartFile image, boolean removeImage) {
        AppUser manager = access.requireManager();
        validate(subject, body);
        AdminMailSender.Image attached = image(image);
        if (attached == null && !removeImage) attached = welcomeImage();
        repository.saveTemplate(WELCOME, subject.trim(), body, enabled,
                attached == null ? null : attached.bytes(), attached == null ? null : attached.contentType(), manager.getId());
        return welcome();
    }

    /** 가입 직후 한 번(WelcomeMailListener). 틀이 꺼져 있거나 메일 설정이 없거나 이메일이 없으면 보내지 않는다. 실패는 로그만 남긴다. */
    public void sendWelcome(UUID userId) {
        try {
            if (!sender.available()) return;
            AdminMailRepository.Template t = repository.template(WELCOME).orElse(null);
            if (t == null || !t.enabled()) return;
            AdminMailRepository.Recipient r = repository.customer(userId).orElse(null);
            if (r == null) return;
            AdminMailSender.Image image = t.image() == null ? null : new AdminMailSender.Image(t.image(), t.imageType());
            sender.send(r.email(), AdminMailRenderer.render(MailAudience.ALL, t.subject(), t.body(), r.name(), image != null), image);
            log.info("admin-mail.welcome-sent userId={}", userId);
        } catch (Exception e) {
            log.warn("admin-mail.welcome-failed userId={} error={}", userId, e.getClass().getSimpleName());
        }
    }

    private AdminMailSender.Image welcomeImage() {
        return repository.template(WELCOME).filter(t -> t.image() != null)
                .map(t -> new AdminMailSender.Image(t.image(), t.imageType())).orElse(null);
    }

    private static WelcomeTemplate view(AdminMailRepository.Template t) {
        String dataUrl = t.image() == null ? null
                : "data:" + t.imageType() + ";base64," + Base64.getEncoder().encodeToString(t.image());
        return new WelcomeTemplate(t.subject(), t.body(), t.enabled(), dataUrl, t.updatedAt());
    }

    private void requireMail() {
        if (!sender.available()) {
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "이 서버는 메일 설정이 없어 보낼 수 없어요.", 503);
        }
    }

    static void validate(String subject, String body) {
        if (subject == null || subject.isBlank()) throw invalid("제목을 써 주세요.");
        if (subject.length() > MAX_SUBJECT) throw invalid("제목은 " + MAX_SUBJECT + "자까지 쓸 수 있어요.");
        if (subject.contains("\n") || subject.contains("\r")) throw invalid("제목은 한 줄로 써 주세요.");
        if (body == null || body.isBlank()) throw invalid("본문을 써 주세요.");
        if (body.length() > MAX_BODY) throw invalid("본문은 " + MAX_BODY + "자까지 쓸 수 있어요.");
    }

    static AdminMailSender.Image image(MultipartFile file) {
        if (file == null || file.isEmpty()) return null;
        if (file.getSize() > MAX_IMAGE_BYTES) throw invalid("이미지는 2MB까지 올릴 수 있어요.");
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if (!IMAGE_TYPES.contains(type)) throw invalid("PNG, JPG, GIF, WEBP 이미지만 올릴 수 있어요.");
        try {
            return new AdminMailSender.Image(file.getBytes(), type);
        } catch (IOException e) {
            throw invalid("이미지를 읽지 못했어요. 다시 올려 주세요.");
        }
    }

    static String emailOf(AppUser user) {
        String email = user.getEmail() == null ? "" : user.getEmail().trim();
        if (email.isEmpty() && user.getLoginId() != null && user.getLoginId().contains("@")) email = user.getLoginId();
        return email.matches(".+@.+") ? email : null;
    }

    static String mask(String email) {
        int at = email.indexOf('@');
        if (at <= 1) return "*" + email.substring(Math.max(at, 0));
        return email.charAt(0) + "*".repeat(Math.min(at - 1, 5)) + email.substring(at);
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }

    private static ApiException conflict(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message, 409);
    }
}
