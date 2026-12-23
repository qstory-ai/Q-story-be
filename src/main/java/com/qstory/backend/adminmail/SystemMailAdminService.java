package com.qstory.backend.adminmail;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.EmailVerificationMailer;
import com.qstory.backend.identity.service.QaAccessService;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 관리자 화면의 자동 메일 문구 고치기. 가입 인증 코드, 비밀번호 재설정, 꼬마 기자단 기사 도착 메일(SystemMail)을 다룬다.
 *
 * <p>권한은 가입 안내 메일과 같이 QaAccessService.requireManager()로 막는다. 저장하면 mail_template 표의 해당 키 한 행을 덮어쓰고,
 * 기본으로 되돌리면 그 행을 지운다. 다음에 나가는 메일부터 바로 바뀐다(캐시 없음).
 * 시험 메일은 견본 값(SystemMail.Token.sample)을 채워 관리자 본인이나 팀 메일로만 보낸다. 기사 메일의 PDF는 붙이지 않는다.
 */
@Service
public class SystemMailAdminService {

    private static final Logger log = LoggerFactory.getLogger(SystemMailAdminService.class);

    /** defaultSubject·defaultBody는 '기본 문구로 되돌리기' 전에 화면에서 비교해 보여 주는 데 쓴다. customized는 저장한 문구를 쓰는 중인지. */
    public record Item(String key, String label, String description, String subject, String body,
            String defaultSubject, String defaultBody, List<SystemMail.Token> tokens, boolean customized, Instant updatedAt) {}

    private final QaAccessService access;
    private final AdminMailRepository repository;
    private final SystemMailTemplates templates;
    private final EmailVerificationMailer mailer;
    private final String teamAddress;

    public SystemMailAdminService(QaAccessService access, AdminMailRepository repository, SystemMailTemplates templates,
            EmailVerificationMailer mailer, @Value("${ADMIN_MAIL_TEAM_ADDRESS:qstoryai@gmail.com}") String teamAddress) {
        this.access = access;
        this.repository = repository;
        this.templates = templates;
        this.mailer = mailer;
        this.teamAddress = teamAddress == null || teamAddress.isBlank() ? null : teamAddress.trim();
    }

    public List<Item> list() {
        access.requireManager();
        return Arrays.stream(SystemMail.values()).map(this::item).toList();
    }

    public Item save(String key, String subject, String body) {
        AppUser manager = access.requireManager();
        SystemMail kind = kind(key);
        String problem = kind.problem(subject, body);
        if (problem != null) throw invalid(problem);
        repository.saveTemplate(kind.key(), subject.trim(), body, true, null, null, manager.getId());
        log.info("system-mail.saved key={}", kind.key());
        return item(kind);
    }

    public Item reset(String key) {
        access.requireManager();
        SystemMail kind = kind(key);
        repository.deleteMailTemplate(kind.key());
        log.info("system-mail.reset key={}", kind.key());
        return item(kind);
    }

    /** 저장 전 문구에 견본 값을 채워 한 통 보낸다. 받는 곳은 본인 또는 팀 메일뿐이다. */
    public AdminMailService.TestResult sendTest(String key, String subject, String body, TestTarget target) {
        AppUser manager = access.requireManager();
        SystemMail kind = kind(key);
        String problem = kind.problem(subject, body);
        if (problem != null) throw invalid(problem);
        if (!mailer.available()) {
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "이 서버는 메일 설정이 없어 보낼 수 없어요.", 503);
        }
        String to = recipient(manager, target);
        SystemMail.Text mail = kind.fill(new SystemMail.Text(subject, body), kind.samples());
        try {
            mailer.sendPlain(to, "[시험] " + mail.subject(), mail.body());
        } catch (Exception e) {
            log.warn("system-mail.test-failed key={} error={}", kind.key(), e.getClass().getSimpleName());
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "메일을 보내지 못했어요. 잠시 뒤 다시 시도해 주세요.", 502);
        }
        return new AdminMailService.TestResult(target == TestTarget.TEAM ? to : AdminMailService.mask(to));
    }

    private Item item(SystemMail kind) {
        boolean customized = templates.stored(kind).isPresent();
        SystemMail.Text now = templates.current(kind);
        return new Item(kind.key(), kind.label(), kind.description(), now.subject(), now.body(),
                kind.defaultSubject(), kind.defaultBody(), kind.tokens(), customized,
                customized ? templates.updatedAt(kind) : null);
    }

    private String recipient(AppUser manager, TestTarget target) {
        if (target == TestTarget.TEAM) {
            if (teamAddress == null) throw invalid("팀 메일 주소가 설정돼 있지 않아요.");
            return teamAddress;
        }
        String to = AdminMailService.emailOf(manager);
        if (to == null) throw invalid("내 계정에 이메일이 없어 시험 메일을 보낼 수 없어요.");
        return to;
    }

    private static SystemMail kind(String key) {
        SystemMail kind = SystemMail.byKey(key);
        if (kind == null) throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "없는 자동 메일이에요.", 404);
        return kind;
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }
}
