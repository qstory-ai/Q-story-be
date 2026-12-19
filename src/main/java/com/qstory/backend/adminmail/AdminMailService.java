package com.qstory.backend.adminmail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.QaAccessService;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 관리자 화면의 회원 메일. 디자인된 가입 안내 메일 문구 저장·켜기와, 홍보·안내 메일을 한 번에 보내기를 맡는다.
 *
 * <p>모든 관리자 기능은 QaAccessService.requireManager()로 막는다(STAFF 또는 승인된 계정 관리자).
 * 한 번에 보내기는 화면에서 본 받는 사람 수(confirmCount)가 지금 수와 같아야 시작한다. 실수로 다른 대상에게 보내는 일을 막는다.
 * 보내기는 전용 풀(adminMailExecutor)에서 한 통씩 0.1초 간격으로 돈다. 받는 주소는 DB에도 로그에도 남기지 않는다.
 */
@Service
public class AdminMailService {

    public static final String WELCOME = "WELCOME";
    /** Winter 1기 사전 신청 시작. 이 시각 전에 가입한 동의자는 (1), 이후는 (2)를 받는다. */
    static final String DEFAULT_PRESALE_OPENS_AT = "2026-12-28T00:00:00+09:00";
    static final int MAX_SUBJECT = 120;
    static final int MAX_TEMPLATE_NAME = 40;
    static final int MAX_SAVED_TEMPLATES = 50;
    static final int MAX_BODY = 10_000;
    static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;
    static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    private static final long SEND_INTERVAL_MS = 100;
    private static final Logger log = LoggerFactory.getLogger(AdminMailService.class);

    /** teamAddress: 시험 메일을 팀 메일함으로도 보낼 수 있게 화면에 보여 줄 주소. 설정이 비어 있으면 null. */
    public record Audience(int marketing, int all, boolean mailEnabled, String teamAddress) {}
    /**
     * presaleOpensAt: 동의자에게 (1)을 보내다 (2)로 바꾸는 기준 시각. marketingVariantNow: 지금 마케팅 동의 보호자가 가입하면 받을 판.
     * 미동의 보호자는 언제나 BASIC이다.
     */
    public record WelcomeTemplate(WelcomeContent content, boolean enabled, Instant updatedAt, WelcomeContent defaults,
            Instant presaleOpensAt, WelcomeVariant marketingVariantNow) {}
    public record WelcomePreview(String subject, String html, WelcomeVariant variant) {}
    public record Started(UUID id, int recipientCount) {}
    public record TestResult(String sentTo) {}

    private final QaAccessService access;
    private final AdminMailRepository repository;
    private final AdminMailSender sender;
    private final Executor executor;
    private final ObjectMapper json;
    private final String teamAddress;
    private final Instant presaleOpensAt;
    private final Clock clock;

    /** presaleOpensAt: application.yml qstory.mail.welcome.presale-opens-at(ISO-8601, 시간대 포함). 기본 2026-12-28 00:00 서울. */
    @Autowired
    public AdminMailService(QaAccessService access, AdminMailRepository repository, AdminMailSender sender,
            @Qualifier("adminMailExecutor") Executor executor, ObjectMapper json,
            @Value("${ADMIN_MAIL_TEAM_ADDRESS:qstoryai@gmail.com}") String teamAddress,
            @Value("${qstory.mail.welcome.presale-opens-at:" + DEFAULT_PRESALE_OPENS_AT + "}") String presaleOpensAt) {
        this(access, repository, sender, executor, json, teamAddress,
                OffsetDateTime.parse(presaleOpensAt.trim()).toInstant(), Clock.systemUTC());
    }

    AdminMailService(QaAccessService access, AdminMailRepository repository, AdminMailSender sender, Executor executor,
            ObjectMapper json, String teamAddress, Instant presaleOpensAt, Clock clock) {
        this.access = access;
        this.repository = repository;
        this.sender = sender;
        this.executor = executor;
        this.json = json;
        this.teamAddress = teamAddress == null || teamAddress.isBlank() ? null : teamAddress.trim();
        this.presaleOpensAt = presaleOpensAt;
        this.clock = clock;
    }

    public Audience audience() {
        access.requireManager();
        return new Audience(repository.recipients(MailAudience.MARKETING).size(),
                repository.recipients(MailAudience.ALL).size(), sender.available(), teamAddress);
    }

    /** 지금 쓰는 내용을 관리자 본인 메일이나 팀 메일로 한 통 보내 본다. 본인 주소는 가려서 돌려준다. */
    public TestResult sendTest(String subject, String body, MailAudience audience, MultipartFile image, TestTarget target) {
        AppUser manager = access.requireManager();
        requireMail();
        validate(subject, body);
        String to = testRecipient(manager, target);
        AdminMailSender.Image attached = image(image);
        try {
            sender.send(to, AdminMailRenderer.render(audience == null ? MailAudience.ALL : audience, subject, body,
                    manager.getDisplayName(), attached != null), attached);
        } catch (Exception e) {
            log.warn("admin-mail.test-failed error={}", e.getClass().getSimpleName());
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "메일을 보내지 못했어요. 잠시 뒤 다시 시도해 주세요.", 502);
        }
        return testResult(to, target);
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

    public List<AdminMailRepository.SavedTemplate> savedTemplates() {
        access.requireManager();
        return repository.savedTemplates();
    }

    /** 홍보·안내 메일 문구를 이름 붙여 저장한다. 같은 이름이 있으면 덮어쓴다. 이미지는 저장하지 않는다. */
    public List<AdminMailRepository.SavedTemplate> saveTemplate(String name, MailAudience audience, String subject, String body) {
        AppUser manager = access.requireManager();
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) throw invalid("템플릿 이름을 써 주세요.");
        if (n.length() > MAX_TEMPLATE_NAME) throw invalid("템플릿 이름은 " + MAX_TEMPLATE_NAME + "자까지 쓸 수 있어요.");
        if (audience == null) throw invalid("받는 사람을 골라 주세요.");
        validate(subject, body);
        if (!repository.savedTemplateExists(n) && repository.savedTemplateCount() >= MAX_SAVED_TEMPLATES) {
            throw invalid("템플릿은 " + MAX_SAVED_TEMPLATES + "개까지 저장할 수 있어요. 안 쓰는 것을 지운 뒤 다시 저장해 주세요.");
        }
        repository.saveTemplateByName(n, audience, subject.trim(), body, manager.getId());
        log.info("admin-mail.template-saved audience={}", audience);
        return repository.savedTemplates();
    }

    public List<AdminMailRepository.SavedTemplate> deleteTemplate(UUID id) {
        access.requireManager();
        if (!repository.deleteSavedTemplate(id)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "이미 지워진 템플릿이에요.", 404);
        }
        log.info("admin-mail.template-deleted id={}", id);
        return repository.savedTemplates();
    }

    /** 가입 안내 메일 편집 화면. 저장한 문구가 없으면 시안 기본 문구를 준다. defaults는 '기본 문구로 되돌리기'에 쓴다. */
    public WelcomeTemplate welcome() {
        access.requireManager();
        AdminMailRepository.Template t = repository.template(WELCOME).orElse(null);
        WelcomeContent c = content(t);
        return new WelcomeTemplate(c, t != null && t.enabled(), t == null ? null : t.updatedAt(), WelcomeContent.DEFAULTS,
                presaleOpensAt, pick(true, c));
    }

    public WelcomeTemplate saveWelcome(Map<String, Object> content, boolean enabled) {
        AppUser manager = access.requireManager();
        WelcomeContent c = WelcomeContent.fill(content);
        c.validate();
        try {
            repository.saveDesignedTemplate(WELCOME, c.subject().trim(), json.writeValueAsString(c.asMap()), enabled, manager.getId());
        } catch (JsonProcessingException e) {
            throw invalid("문구를 저장하지 못했어요.");
        }
        log.info("admin-mail.welcome-saved enabled={}", enabled);
        return welcome();
    }

    /**
     * 저장 전 문구로 만든 메일을 그대로 보여 준다. 이미지는 data URL로 바꿔 넣는다.
     * variant를 주면 그 판을, 없으면 예전 화면처럼 marketing으로 고른다(동의자면 지금 시각 기준 (1)이나 (2), 아니면 (3)).
     */
    public WelcomePreview previewWelcome(Map<String, Object> content, WelcomeVariant variant, boolean marketing) {
        AppUser manager = access.requireManager();
        WelcomeContent c = WelcomeContent.fill(content);
        c.validate();
        WelcomeVariant v = variant != null ? variant : pick(marketing, c);
        WelcomeMailRenderer.Rendered mail = WelcomeMailRenderer.render(c, v, manager.getDisplayName());
        return new WelcomePreview(mail.subject(), WelcomeMailImages.withDataUrls(mail.html(), mail.imageIds()), v);
    }

    /** 저장 전 문구로 만든 가입 안내 메일을 관리자 본인이나 팀 메일로 한 통 보낸다. */
    public TestResult sendWelcomeTest(Map<String, Object> content, WelcomeVariant variant, boolean marketing, TestTarget target) {
        AppUser manager = access.requireManager();
        requireMail();
        WelcomeContent c = WelcomeContent.fill(content);
        c.validate();
        String to = testRecipient(manager, target);
        try {
            sendDesigned(to, c, variant != null ? variant : pick(marketing, c), manager.getDisplayName());
        } catch (Exception e) {
            log.warn("admin-mail.welcome-test-failed error={}", e.getClass().getSimpleName());
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "메일을 보내지 못했어요. 잠시 뒤 다시 시도해 주세요.", 502);
        }
        return testResult(to, target);
    }

    /**
     * 가입 직후 한 번(WelcomeMailListener). 보호자(PARENT)에게만 보낸다. 판은 WelcomeVariant.pick으로 고른다.
     * 마케팅 수신 동의자는 사전 신청 기준일 전이면 (1), 이후면 (2), 미동의자는 (3). 틀이 꺼져 있거나 메일 설정·이메일이 없으면
     * 보내지 않는다. 실패는 로그만 남긴다.
     */
    public void sendWelcome(UUID userId) {
        try {
            if (!sender.available()) return;
            AdminMailRepository.Template t = repository.template(WELCOME).orElse(null);
            if (t == null || !t.enabled()) return;
            AdminMailRepository.WelcomeRecipient r = repository.welcomeRecipient(userId).orElse(null);
            if (r == null || !"PARENT".equals(r.role())) return;
            WelcomeContent c = content(t);
            WelcomeVariant variant = pick(r.marketing(), c);
            sendDesigned(r.email(), c, variant, r.name());
            log.info("admin-mail.welcome-sent userId={} variant={}", userId, variant);
        } catch (Exception e) {
            log.warn("admin-mail.welcome-failed userId={} error={}", userId, e.getClass().getSimpleName());
        }
    }

    private WelcomeVariant pick(boolean marketing, WelcomeContent c) {
        return WelcomeVariant.pick(marketing, c.winterEnabled(), clock.instant(), presaleOpensAt);
    }

    private void sendDesigned(String to, WelcomeContent c, WelcomeVariant variant, String name) throws Exception {
        WelcomeMailRenderer.Rendered mail = WelcomeMailRenderer.render(c, variant, name);
        sender.send(to, mail.plain(), WelcomeMailImages.inline(mail.imageIds()), c.replyTo());
    }

    @SuppressWarnings("unchecked")
    private WelcomeContent content(AdminMailRepository.Template t) {
        if (t == null || t.content() == null || t.content().isBlank()) return WelcomeContent.DEFAULTS;
        try {
            return WelcomeContent.fill(json.readValue(t.content(), Map.class));
        } catch (JsonProcessingException e) {
            log.warn("admin-mail.welcome-content-unreadable");
            return WelcomeContent.DEFAULTS;
        }
    }

    /**
     * 시험 메일 받는 곳. 팀 메일은 서버 설정(ADMIN_MAIL_TEAM_ADDRESS)에 고정된 주소만 쓴다.
     * 화면에서 주소를 받지 않으므로 관리자 화면이 아무 주소로나 메일을 보내는 통로가 되지 않는다.
     */
    private String testRecipient(AppUser manager, TestTarget target) {
        if (target == TestTarget.TEAM) {
            if (teamAddress == null) throw invalid("팀 메일 주소가 설정돼 있지 않아요.");
            return teamAddress;
        }
        String to = emailOf(manager);
        if (to == null) throw invalid("내 계정에 이메일이 없어 시험 메일을 보낼 수 없어요.");
        return to;
    }

    /** 팀 메일은 다 같이 쓰는 주소라 그대로, 본인 주소는 가려서 돌려준다. */
    private static TestResult testResult(String to, TestTarget target) {
        return new TestResult(target == TestTarget.TEAM ? to : mask(to));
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
