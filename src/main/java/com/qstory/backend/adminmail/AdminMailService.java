package com.qstory.backend.adminmail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.mailoptout.MailOptOut;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import javax.imageio.ImageIO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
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
    static final int MAX_SUBJECT = 120;
    static final int MAX_TEMPLATE_NAME = 40;
    static final int MAX_SAVED_TEMPLATES = 50;
    static final int MAX_BODY = 10_000;
    static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;
    static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    /** 본문에 넣는 사진. 메일 앱 대부분이 webp를 못 보여 줘서 뺐다. */
    static final Set<String> PHOTO_TYPES = Set.of("image/png", "image/jpeg", "image/gif");
    /** 메일 한 통에 붙는 올린 사진 합계. SES 한 통 한도(10MB)는 base64로 1.37배 커지는 것까지 센다. */
    static final long MAX_PHOTOS_PER_MAIL = 6L * 1024 * 1024;
    static final int MAX_PHOTO_NAME = 60;
    private static final String KEY_CHARS = "abcdefghijkmnpqrstuvwxyz23456789";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long SEND_INTERVAL_MS = 100;
    private static final Logger log = LoggerFactory.getLogger(AdminMailService.class);

    /** teamAddress: 시험 메일을 팀 메일함으로도 보낼 수 있게 화면에 보여 줄 주소. 설정이 비어 있으면 null. */
    /** winterPrereg: 겨울방학 모험대 사전신청자 중 구매 안내 메일 받기를 고른 사람 수(이미 산 사람은 뺀다). */
    /** marketingNotPrereg: 마케팅 수신 동의 회원 중 아직 사전신청하지 않은 사람 수(사전신청 오픈 안내용). */
    public record Audience(int marketing, int all, boolean mailEnabled, String teamAddress, int winterPrereg,
                           int marketingNotPrereg) {}
    /** 메일에 넣은 이벤트와 단계. phase는 0부터 센 단계 번호. */
    public record EventRef(UUID eventId, String code, String name, int phase, String phaseName) {
        static EventRef of(MailEvent.Slot s) {
            return s == null ? null : new EventRef(s.event().id(), s.event().code(), s.event().name(), s.phaseIndex(), s.phase().name());
        }
    }
    /**
     * activeEventNow: 지금 마케팅 동의 보호자가 가입하면 받을 이벤트와 단계. 진행 중인 이벤트가 없으면 null(기본판).
     * 미동의 보호자는 언제나 기본판이다.
     */
    public record WelcomeTemplate(WelcomeContent content, boolean enabled, Instant updatedAt, WelcomeContent defaults,
            EventRef activeEventNow) {}
    /** event가 null이면 기본판(광고 없음). */
    public record WelcomePreview(String subject, String html, EventRef event) {}
    /** 이벤트 만들기·고치기 요청. 시각은 ISO-8601(시간대 포함). */
    public record EventInput(String code, String name, boolean enabled, Instant startsAt, Instant endsAt,
            MailEvent.Block block, List<MailEvent.Phase> phases) {}
    public record Started(UUID id, int recipientCount) {}

    /** 미리 만든 메일 한 통(받는 주소, 제목·본문·HTML, cid 그림). 자동 메일 틀로 보내는 단체 메일(할인 구매 안내)이 쓴다. */
    public record Prepared(String email, AdminMailRenderer.Rendered mail, Map<String, AdminMailSender.Image> inline) {}
    public record TestResult(String sentTo) {}

    private final QaAccessService access;
    private final AdminMailRepository repository;
    private final MailEventRepository events;
    private final MailImageRepository photos;
    private final AdminMailSender sender;
    private final Executor executor;
    private final ObjectMapper json;
    private final String teamAddress;
    private final Clock clock;
    /** 광고 메일마다 넣는 수신 거부 링크. 없으면(테스트) 링크 줄을 붙이지 않는다. */
    private MailOptOut optOut;

    @Autowired
    public AdminMailService(QaAccessService access, AdminMailRepository repository, MailEventRepository events,
            MailImageRepository photos, AdminMailSender sender, @Qualifier("adminMailExecutor") Executor executor, ObjectMapper json,
            @Value("${ADMIN_MAIL_TEAM_ADDRESS:qstoryai@gmail.com}") String teamAddress) {
        this(access, repository, events, photos, sender, executor, json, teamAddress, Clock.systemUTC());
    }

    /** clock: 진행 중인 이벤트와 단계를 고를 지금 시각. 테스트는 고정 시계를 넣는다. */
    AdminMailService(QaAccessService access, AdminMailRepository repository, MailEventRepository events, MailImageRepository photos,
            AdminMailSender sender, Executor executor, ObjectMapper json, String teamAddress, Clock clock) {
        this.access = access;
        this.repository = repository;
        this.events = events;
        this.photos = photos;
        this.sender = sender;
        this.executor = executor;
        this.json = json;
        this.teamAddress = teamAddress == null || teamAddress.isBlank() ? null : teamAddress.trim();
        this.clock = clock;
    }

    public Audience audience() {
        access.requireManager();
        return new Audience(repository.recipients(MailAudience.MARKETING).size(),
                repository.recipients(MailAudience.ALL).size(), sender.available(), teamAddress,
                repository.recipients(MailAudience.WINTER_PREREG_PURCHASE).size(),
                repository.recipients(MailAudience.MARKETING_NOT_PREREG).size());
    }

    /** 지금 쓰는 내용을 관리자 본인 메일이나 팀 메일로 한 통 보내 본다. 본인 주소는 가려서 돌려준다. */
    public TestResult sendTest(String subject, String body, MailAudience audience, MultipartFile image, TestTarget target) {
        AppUser manager = access.requireManager();
        requireMail();
        validate(subject, body);
        String to = testRecipient(manager, target);
        AdminMailSender.Image attached = image(image);
        AdminMailRenderer.Rendered mail = AdminMailRenderer.render(audience == null ? MailAudience.ALL : audience, subject, body,
                manager.getDisplayName(), attached != null);
        Map<String, AdminMailSender.Image> inline = campaignInline(attached, photoFiles(mail.html()));
        try {
            sender.send(to, mail, inline, null);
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
        // 사진은 보내기 전에 한 번만 읽는다. 없는 사진이면 여기서 멈춘다.
        Map<String, AdminMailSender.Image> photoFiles =
                photoFiles(AdminMailRenderer.render(audience, subject, body, null, attached != null).html());
        if (repository.sendingInProgress()) throw conflict("보내는 중인 메일이 있어요. 끝난 뒤 다시 보내 주세요.");
        List<AdminMailRepository.Recipient> recipients = repository.recipients(audience);
        if (recipients.isEmpty()) throw invalid("받을 사람이 없어요.");
        if (confirmCount == null || confirmCount != recipients.size()) {
            throw conflict("받는 사람 수가 바뀌었어요. 지금 " + recipients.size() + "명이에요. 확인하고 다시 보내 주세요.");
        }
        UUID id = repository.createCampaign(audience, subject.trim(), body, attached != null, recipients.size(), manager.getId());
        try {
            executor.execute(() -> sendAll(id, audience, subject, body, attached, photoFiles, recipients));
        } catch (RejectedExecutionException e) {
            repository.finish(id, 0, recipients.size());
            throw conflict("지금은 보낼 수 없어요. 잠시 뒤 다시 시도해 주세요.");
        }
        log.info("admin-mail.campaign-started id={} audience={} recipients={}", id, audience, recipients.size());
        return new Started(id, recipients.size());
    }

    /**
     * 미리 만든 메일들을 단체 메일 한 건으로 보낸다. 보내는 중 막기, 받는 사람 수 확인, 기록(admin_mail_campaign), 한 통씩 쉬며 보내기는
     * startCampaign과 같다. 권한 확인은 부르는 쪽(SystemMailAdminService)이 먼저 한다.
     */
    public Started startPrepared(MailAudience audience, String subject, String body, List<Prepared> mails, Integer confirmCount,
            UUID managerId) {
        requireMail();
        if (repository.sendingInProgress()) throw conflict("보내는 중인 메일이 있어요. 끝난 뒤 다시 보내 주세요.");
        if (mails.isEmpty()) throw invalid("받을 사람이 없어요.");
        if (confirmCount == null || confirmCount != mails.size()) {
            throw conflict("받는 사람 수가 바뀌었어요. 지금 " + mails.size() + "명이에요. 확인하고 다시 보내 주세요.");
        }
        UUID id = repository.createCampaign(audience, subject.trim(), body, false, mails.size(), managerId);
        try {
            executor.execute(() -> sendPrepared(id, mails));
        } catch (RejectedExecutionException e) {
            repository.finish(id, 0, mails.size());
            throw conflict("지금은 보낼 수 없어요. 잠시 뒤 다시 시도해 주세요.");
        }
        log.info("admin-mail.prepared-started id={} audience={} recipients={}", id, audience, mails.size());
        return new Started(id, mails.size());
    }

    void sendPrepared(UUID id, List<Prepared> mails) {
        int sent = 0;
        int failed = 0;
        for (Prepared m : mails) {
            try {
                sender.send(m.email(), m.mail(), m.inline(), null);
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
        repository.finish(id, sent, failed + (mails.size() - sent - failed));
        log.info("admin-mail.campaign-done id={} sent={} failed={}", id, sent, failed);
    }

    @Autowired(required = false)
    void setOptOut(MailOptOut optOut) {
        this.optOut = optOut;
    }

    /** 받는 사람 한 명의 수신 거부 주소. 마케팅 메일은 계정, 사전신청 구매 안내는 신청에 묶인다. 서비스 안내 메일은 null. */
    String unsubscribeUrl(MailAudience audience, AdminMailRepository.Recipient r) {
        if (optOut == null || r.ref() == null) return null;
        return switch (audience) {
            case MARKETING, MARKETING_NOT_PREREG -> optOut.unsubscribeUrl(MailOptOut.Purpose.MARKETING, r.ref());
            case WINTER_PREREG_PURCHASE -> optOut.unsubscribeUrl(MailOptOut.Purpose.PREREG_MAIL, r.ref());
            case ALL -> null;
        };
    }

    void sendAll(UUID id, MailAudience audience, String subject, String body, AdminMailSender.Image image,
            Map<String, AdminMailSender.Image> photoFiles, List<AdminMailRepository.Recipient> recipients) {
        Map<String, AdminMailSender.Image> inline = campaignInline(image, photoFiles);
        int sent = 0;
        int failed = 0;
        for (AdminMailRepository.Recipient r : recipients) {
            try {
                sender.send(r.email(), AdminMailRenderer.render(audience, subject, body, r.name(), image != null,
                        unsubscribeUrl(audience, r)), inline, null);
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
                EventRef.of(activeSlot()));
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
     * eventId를 주면 그 이벤트(꺼져 있거나 기간 밖이어도)의 phase 단계를 넣는다. phase가 없으면 지금 단계, 기간 밖이면 첫 단계.
     * eventId가 없으면 marketing으로 고른다. true면 지금 동의자가 받을 판(진행 중인 이벤트가 없으면 기본판), false면 기본판.
     */
    public WelcomePreview previewWelcome(Map<String, Object> content, UUID eventId, Integer phase, boolean marketing) {
        AppUser manager = access.requireManager();
        WelcomeContent c = WelcomeContent.fill(content);
        c.validate();
        MailEvent.Slot slot = slot(eventId, phase, marketing);
        WelcomeMailRenderer.Rendered mail = WelcomeMailRenderer.render(c, slot, manager.getDisplayName(), true);
        String html = WelcomeMailImages.withDataUrls(mail.html(), mail.imageIds());
        return new WelcomePreview(mail.subject(), withDataUrls(html, photoFiles(html)), EventRef.of(slot));
    }

    /** 저장 전 문구로 만든 가입 안내 메일을 관리자 본인이나 팀 메일로 한 통 보낸다. 판 고르기는 미리보기와 같다. */
    public TestResult sendWelcomeTest(Map<String, Object> content, UUID eventId, Integer phase, boolean marketing, TestTarget target) {
        AppUser manager = access.requireManager();
        requireMail();
        WelcomeContent c = WelcomeContent.fill(content);
        c.validate();
        MailEvent.Slot slot = slot(eventId, phase, marketing);
        String to = testRecipient(manager, target);
        try {
            sendDesigned(to, c, slot, manager.getDisplayName());
        } catch (Exception e) {
            log.warn("admin-mail.welcome-test-failed error={}", e.getClass().getSimpleName());
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "메일을 보내지 못했어요. 잠시 뒤 다시 시도해 주세요.", 502);
        }
        return testResult(to, target);
    }

    /**
     * 가입 직후 한 번(WelcomeMailListener). 보호자(PARENT)에게만 보낸다.
     * 마케팅 수신 동의자이고 지금 진행 중인 이벤트가 있으면 광고판(공통 본문 + 이벤트 블록 + 지금 단계 문구·버튼), 아니면 기본판.
     * 틀이 꺼져 있거나 메일 설정·이메일이 없으면 보내지 않는다. 실패는 로그만 남긴다.
     */
    public void sendWelcome(UUID userId) {
        try {
            if (!sender.available()) return;
            AdminMailRepository.Template t = repository.template(WELCOME).orElse(null);
            if (t == null || !t.enabled()) return;
            AdminMailRepository.WelcomeRecipient r = repository.welcomeRecipient(userId).orElse(null);
            if (r == null || !"PARENT".equals(r.role())) return;
            MailEvent.Slot slot = r.marketing() ? activeSlot() : null;
            sendDesigned(r.email(), content(t), slot, r.name());
            log.info("admin-mail.welcome-sent userId={} event={} phase={}", userId,
                    slot == null ? "-" : slot.event().code(), slot == null ? "-" : slot.phaseIndex());
        } catch (Exception e) {
            log.warn("admin-mail.welcome-failed userId={} error={}", userId, e.getClass().getSimpleName());
        }
    }

    public List<MailEvent> events() {
        access.requireManager();
        return events.events();
    }

    public MailEvent createEvent(EventInput in) {
        AppUser manager = access.requireManager();
        MailEvent e = draft(null, in);
        if (events.codeTaken(e.code(), null)) throw conflict("같은 코드의 이벤트가 있어요.");
        UUID id;
        try {
            id = events.insert(e, manager.getId());
        } catch (DuplicateKeyException ex) {
            throw conflict("같은 코드의 이벤트가 있어요.");
        }
        log.info("admin-mail.event-created code={} enabled={}", e.code(), e.enabled());
        return events.event(id).orElseThrow();
    }

    public MailEvent updateEvent(UUID id, EventInput in) {
        AppUser manager = access.requireManager();
        MailEvent e = draft(id, in);
        if (events.codeTaken(e.code(), id)) throw conflict("같은 코드의 이벤트가 있어요.");
        try {
            if (!events.update(id, e, manager.getId())) throw notFound();
        } catch (DuplicateKeyException ex) {
            throw conflict("같은 코드의 이벤트가 있어요.");
        }
        log.info("admin-mail.event-updated code={} enabled={}", e.code(), e.enabled());
        return events.event(id).orElseThrow(AdminMailService::notFound);
    }

    public MailEvent setEventEnabled(UUID id, boolean enabled) {
        AppUser manager = access.requireManager();
        if (!events.setEnabled(id, enabled, manager.getId())) throw notFound();
        log.info("admin-mail.event-enabled id={} enabled={}", id, enabled);
        return events.event(id).orElseThrow(AdminMailService::notFound);
    }

    private static MailEvent draft(UUID id, EventInput in) {
        if (in == null) throw invalid("이벤트 내용을 보내 주세요.");
        MailEvent e = new MailEvent(id, in.code() == null ? null : in.code().trim(), in.name(), in.enabled(), in.startsAt(),
                in.endsAt(), in.block(), in.phases(), null, null);
        e.validate();
        return e;
    }

    /** 지금 마케팅 동의자가 가입하면 넣을 이벤트와 단계. 없으면 null. */
    private MailEvent.Slot activeSlot() {
        return MailEvent.active(events.events(), clock.instant()).orElse(null);
    }

    private MailEvent.Slot slot(UUID eventId, Integer phase, boolean marketing) {
        if (eventId == null) return marketing ? activeSlot() : null;
        MailEvent e = events.event(eventId).orElseThrow(AdminMailService::notFound);
        if (e.phases().isEmpty()) throw invalid("이 이벤트에는 단계가 없어요.");
        int i = phase != null ? phase : e.phaseAt(clock.instant()).orElse(0);
        if (i < 0 || i >= e.phases().size()) throw invalid("없는 단계예요.");
        return new MailEvent.Slot(e, i);
    }

    private void sendDesigned(String to, WelcomeContent c, MailEvent.Slot slot, String name) throws Exception {
        WelcomeMailRenderer.Rendered mail = WelcomeMailRenderer.render(c, slot, name);
        Map<String, AdminMailSender.Image> inline = new LinkedHashMap<>(WelcomeMailImages.inline(mail.imageIds()));
        photoFiles(mail.html()).forEach((key, file) -> inline.put("photo-" + key, file));
        sender.send(to, mail.plain(), inline, c.replyTo());
    }

    /** 올린 사진 목록(최근 100장). 파일은 빼고 이름·크기만. */
    public List<MailImageRepository.Info> photos() {
        access.requireManager();
        return photos.recent(100);
    }

    /**
     * 메일 본문에 넣을 사진을 올린다. PNG·JPG·GIF, 2MB까지. 돌려준 키를 [사진:키]로 본문에 쓴다.
     * 키는 헷갈리는 글자(l, o, 0, 1)를 뺀 8자다. 사진은 지우지 않는다. 이미 보낸 메일이 같은 키를 가리킬 수 있어서다.
     */
    public MailImageRepository.Info uploadPhoto(MultipartFile file, String name) {
        AppUser manager = access.requireManager();
        if (file == null || file.isEmpty()) throw invalid("사진 파일을 골라 주세요.");
        if (file.getSize() > MAX_IMAGE_BYTES) throw invalid("사진은 2MB까지 올릴 수 있어요.");
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase();
        if ("image/jpg".equals(type)) type = "image/jpeg";
        if (!PHOTO_TYPES.contains(type)) throw invalid("PNG, JPG, GIF 사진만 올릴 수 있어요. WEBP는 메일 앱에서 안 보일 수 있어요.");
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw invalid("사진을 읽지 못했어요. 다시 올려 주세요.");
        }
        BufferedImage read;
        try {
            read = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            read = null;
        }
        if (read == null) throw invalid("사진 파일이 아니거나 깨져 있어요.");
        String n = name == null || name.isBlank() ? file.getOriginalFilename() : name;
        n = n == null ? "" : n.strip();
        if (n.length() > MAX_PHOTO_NAME) n = n.substring(0, MAX_PHOTO_NAME);
        for (int i = 0; i < 5; i++) {
            String key = newKey();
            if (photos.keyTaken(key)) continue;
            try {
                photos.insert(key, n, new AdminMailSender.Image(bytes, type), read.getWidth(), read.getHeight(), manager.getId());
            } catch (DuplicateKeyException e) {
                continue;
            }
            log.info("admin-mail.photo-uploaded key={} bytes={}", key, bytes.length);
            return photos.info(key).orElseThrow();
        }
        throw conflict("사진을 저장하지 못했어요. 다시 올려 주세요.");
    }

    /** 관리자 화면 미리보기용 사진 파일. */
    public AdminMailSender.Image photoFile(String key) {
        access.requireManager();
        if (key == null || !key.matches("[a-z0-9]{8}")) throw photoNotFound(key);
        AdminMailSender.Image file = photos.files(List.of(key)).get(key);
        if (file == null) throw photoNotFound(key);
        return file;
    }

    /** HTML이 가리키는 올린 사진(키 → 파일). 없는 사진이 있거나 합계가 너무 크면 보내기 전에 멈춘다. */
    Map<String, AdminMailSender.Image> photoFiles(String html) {
        Set<String> keys = MailHtml.photoKeys(html);
        if (keys.isEmpty()) return Map.of();
        Map<String, AdminMailSender.Image> files = photos.files(keys);
        for (String key : keys) {
            if (!files.containsKey(key)) throw photoNotFound(key);
        }
        long total = files.values().stream().mapToLong(f -> f.bytes().length).sum();
        if (total > MAX_PHOTOS_PER_MAIL) {
            throw invalid("메일 한 통에 넣은 사진이 모두 " + (total / 1024 / 1024 + 1) + "MB예요. 6MB 아래로 줄여 주세요.");
        }
        return files;
    }

    private static Map<String, AdminMailSender.Image> campaignInline(AdminMailSender.Image image,
            Map<String, AdminMailSender.Image> photoFiles) {
        Map<String, AdminMailSender.Image> inline = new LinkedHashMap<>();
        if (image != null) inline.put(AdminMailRenderer.IMAGE_CID, image);
        photoFiles.forEach((key, file) -> inline.put("photo-" + key, file));
        return inline;
    }

    private static String withDataUrls(String html, Map<String, AdminMailSender.Image> photoFiles) {
        String out = html;
        for (Map.Entry<String, AdminMailSender.Image> e : photoFiles.entrySet()) {
            AdminMailSender.Image img = e.getValue();
            out = out.replace("cid:photo-" + e.getKey(),
                    "data:" + img.contentType() + ";base64," + Base64.getEncoder().encodeToString(img.bytes()));
        }
        return out;
    }

    private static String newKey() {
        StringBuilder k = new StringBuilder(8);
        for (int i = 0; i < 8; i++) k.append(KEY_CHARS.charAt(RANDOM.nextInt(KEY_CHARS.length())));
        return k.toString();
    }

    private static ApiException photoNotFound(String key) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED,
                "없는 사진이에요: [사진:" + key + "]. 사진 목록에서 다시 넣어 주세요.", 404);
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
        MailHtml.requirePhotoMarks("본문", body);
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

    private static ApiException notFound() {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, "없는 이벤트예요.", 404);
    }

    private static ApiException conflict(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message, 409);
    }
}
