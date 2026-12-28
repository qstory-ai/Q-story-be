package com.qstory.backend.adminmail;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.EmailVerificationMailer;
import com.qstory.backend.identity.service.QaAccessService;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
 * HTML 메일 세 가지(SystemMailSlots)는 칸별로 고쳐 content 칸에 JSON으로 저장하고, 미리보기와 시험 메일도 HTML로 만든다.
 */
@Service
public class SystemMailAdminService {

    private static final Logger log = LoggerFactory.getLogger(SystemMailAdminService.class);

    /**
     * defaultSubject·defaultBody는 '기본 문구로 되돌리기' 전에 화면에서 비교해 보여 주는 데 쓴다. customized는 저장한 문구를 쓰는 중인지.
     * html이면 본문 대신 slots(칸)를 고친다. 이때 body·defaultBody는 칸 값으로 만든 글자 본문이라 읽기만 한다. 글자 메일이면 slots는 비어 있다.
     */
    public record Item(String key, String label, String description, String subject, String body,
            String defaultSubject, String defaultBody, List<SystemMail.Token> tokens, boolean customized, Instant updatedAt,
            boolean html, List<SlotItem> slots) {}

    /** 칸 하나. value는 지금 쓰는 값(저장 안 했으면 기본값)이다. */
    public record SlotItem(String name, String label, String description, String defaultValue, String value, boolean multiline) {}

    /** 저장 전 문구로 만든 미리보기. html은 그림을 data: 주소로 넣은 HTML(글자 메일이면 null), problem은 저장을 막는 문제(없으면 null). */
    public record Preview(String subject, String text, String html, String problem) {}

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

    public Item save(String key, String subject, String body, Map<String, String> slots) {
        AppUser manager = access.requireManager();
        SystemMail kind = kind(key);
        if (SystemMailSlots.has(kind)) {
            Map<String, String> merged = SystemMailSlots.merge(kind, slots);
            String problem = SystemMailSlots.problem(kind, subject, merged);
            if (problem != null) throw invalid(problem);
            repository.saveDesignedTemplate(kind.key(), subject.trim(),
                    SystemMailTemplates.writeSlots(SystemMailSlots.changed(kind, merged)), true, manager.getId());
            log.info("system-mail.saved key={} slots={}", kind.key(), SystemMailSlots.changed(kind, merged).size());
            return item(kind);
        }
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

    /**
     * 저장 전 문구에 견본 값을 채운 미리보기. 문제가 있어도 막지 않고 problem에 담아 돌려준다(입력하는 동안 계속 부르기 때문).
     * 사전신청 완료 메일은 상품을 안 고른 경우(두 가격)와 구매 안내 메일 받기로 그린다.
     */
    public Preview preview(String key, String subject, String body, Map<String, String> slots) {
        access.requireManager();
        SystemMail kind = kind(key);
        String safeSubject = subject == null ? "" : subject;
        if (!SystemMailSlots.has(kind)) {
            String safeBody = body == null ? "" : body;
            SystemMail.Text t = kind.fill(new SystemMail.Text(safeSubject, safeBody), kind.samples());
            return new Preview(t.subject(), t.body(), null, kind.problem(subject, body));
        }
        Map<String, String> merged = SystemMailSlots.merge(kind, slots);
        SystemMailTemplates.HtmlMail mail = SystemMailTemplates.html(kind, safeSubject, merged, kind.samples(), null, true);
        return new Preview(mail.text().subject(), mail.text().body(), SystemMailHtml.preview(mail.html()),
                SystemMailSlots.problem(kind, subject, merged));
    }

    /** 저장 전 문구에 견본 값을 채워 한 통 보낸다. 받는 곳은 본인 또는 팀 메일뿐이다. HTML 메일은 HTML로 보낸다. */
    public AdminMailService.TestResult sendTest(String key, String subject, String body, Map<String, String> slots, TestTarget target) {
        AppUser manager = access.requireManager();
        SystemMail kind = kind(key);
        boolean html = SystemMailSlots.has(kind);
        Map<String, String> merged = SystemMailSlots.merge(kind, slots);
        String problem = html ? SystemMailSlots.problem(kind, subject, merged) : kind.problem(subject, body);
        if (problem != null) throw invalid(problem);
        if (!mailer.available()) {
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "이 서버는 메일 설정이 없어 보낼 수 없어요.", 503);
        }
        String to = recipient(manager, target);
        try {
            if (html) {
                SystemMailTemplates.HtmlMail mail = SystemMailTemplates.html(kind, subject, merged, kind.samples(), null, true);
                mailer.sendHtml(to, "[시험] " + mail.text().subject(), mail.text().body(), mail.html());
            } else {
                SystemMail.Text mail = kind.fill(new SystemMail.Text(subject, body), kind.samples());
                mailer.sendPlain(to, "[시험] " + mail.subject(), mail.body());
            }
        } catch (Exception e) {
            log.warn("system-mail.test-failed key={} error={}", kind.key(), e.getClass().getSimpleName());
            throw ApiException.contractError(ErrorCode.INTERNAL_ERROR, "메일을 보내지 못했어요. 잠시 뒤 다시 시도해 주세요.", 502);
        }
        return new AdminMailService.TestResult(target == TestTarget.TEAM ? to : AdminMailService.mask(to));
    }

    private Item item(SystemMail kind) {
        boolean customized = templates.stored(kind).isPresent();
        SystemMail.Text now = templates.current(kind);
        Map<String, String> values = templates.slots(kind);
        List<SlotItem> slots = SystemMailSlots.of(kind).stream()
                .map(s -> new SlotItem(s.name(), s.label(), s.description(), s.defaultValue(), values.get(s.name()), s.multiline()))
                .toList();
        return new Item(kind.key(), kind.label(), kind.description(), now.subject(), now.body(),
                kind.defaultSubject(), kind.defaultBody(), kind.tokens(), customized,
                customized ? templates.updatedAt(kind) : null, SystemMailSlots.has(kind), slots);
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
