package com.qstory.backend.adminmail;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.EmailVerificationMailer;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.mailoptout.MailOptOut;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
 * HTML 메일(SystemMailSlots)은 칸별로 고쳐 content 칸에 JSON으로 저장하고, 미리보기와 시험 메일도 HTML로 만든다.
 * 미리보기·시험 메일은 고른 상품(product: BASIC·PREMIUM, 없으면 상품 미선택)으로 그린다.
 *
 * <p>1월 4일 할인 구매 안내(WINTER_PURCHASE_GUIDE)는 단체 메일처럼 한 번에 보낸다. 운영 서버는 1월 4일 오전 9시에
 * WinterPurchaseGuideScheduler가 sendGuideAutomatically로 보내고, 관리자가 sendGuide로 먼저 보낼 수도 있다. 어느 쪽이든 한 번만 나간다.
 * 받는 사람은 사전신청 구매 안내 받는 사람(AdminMailRepository.WINTER_PREREG_PURCHASE)과 같고, 각자 고른 상품의 가격으로 그린다.
 * 광고 메일이라 제목 앞에 (광고)를, 글자 본문 끝에 수신 동의 안내와 보내는 곳을 붙인다.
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

    /** 할인 구매 안내를 받을 사람 수. 상품별로 나눠 보여 준다(undecided는 고르지 않음). */
    public record GuideAudience(int total, int basic, int premium, int undecided) {}

    private final QaAccessService access;
    private final AdminMailRepository repository;
    private final SystemMailTemplates templates;
    private final EmailVerificationMailer mailer;
    private final AdminMailService campaigns;
    private final String teamAddress;
    private final String webBaseUrl;
    /** 받는 사람마다 다른 수신 거부 링크. 없으면(테스트) 예전처럼 사전 신청 내역 주소를 쓴다. */
    private MailOptOut optOut;

    /** 상품별로 한 번 그린 메일에 먼저 넣어 두고, 받는 사람마다 그 사람의 수신 거부 주소로 바꾸는 자리. */
    static final String OPT_OUT_PLACEHOLDER = "https://optout.qstory.invalid/u";

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setOptOut(MailOptOut optOut) {
        this.optOut = optOut;
    }

    public SystemMailAdminService(QaAccessService access, AdminMailRepository repository, SystemMailTemplates templates,
            EmailVerificationMailer mailer, AdminMailService campaigns,
            @Value("${ADMIN_MAIL_TEAM_ADDRESS:qstoryai@gmail.com}") String teamAddress,
            @Value("${QSTORY_WEB_BASE_URL:https://demo.qstory.ai.kr}") String webBaseUrl) {
        this.access = access;
        this.repository = repository;
        this.templates = templates;
        this.mailer = mailer;
        this.campaigns = campaigns;
        this.teamAddress = teamAddress == null || teamAddress.isBlank() ? null : teamAddress.trim();
        String base = webBaseUrl == null ? "" : webBaseUrl.trim();
        this.webBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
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
     * product(BASIC·PREMIUM)를 주면 그 상품으로, 없으면 상품을 안 고른 경우로 그린다.
     */
    public Preview preview(String key, String subject, String body, Map<String, String> slots, String product) {
        access.requireManager();
        SystemMail kind = kind(key);
        String safeSubject = subject == null ? "" : subject;
        if (!SystemMailSlots.has(kind)) {
            String safeBody = body == null ? "" : body;
            SystemMail.Text t = kind.fill(new SystemMail.Text(safeSubject, safeBody), kind.samples());
            return new Preview(t.subject(), t.body(), null, kind.problem(subject, body));
        }
        Map<String, String> merged = SystemMailSlots.merge(kind, slots);
        String code = productCode(product);
        SystemMailTemplates.HtmlMail mail = SystemMailTemplates.html(kind, safeSubject, merged, samples(kind, code), code, true);
        return new Preview(adSubject(kind, mail.text().subject()), adText(kind, mail.text().body()), SystemMailHtml.preview(mail.html()),
                SystemMailSlots.problem(kind, subject, merged));
    }

    /** 저장 전 문구에 견본 값을 채워 한 통 보낸다. 받는 곳은 본인 또는 팀 메일뿐이다. HTML 메일은 HTML로 보낸다. */
    public AdminMailService.TestResult sendTest(String key, String subject, String body, Map<String, String> slots, TestTarget target,
            String product) {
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
                String code = productCode(product);
                SystemMailTemplates.HtmlMail mail = SystemMailTemplates.html(kind, subject, merged, samples(kind, code), code, true);
                mailer.sendHtml(to, "[시험] " + adSubject(kind, mail.text().subject()), adText(kind, mail.text().body()), mail.html());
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

    /** 할인 구매 안내를 지금 보내면 받을 사람 수. */
    public GuideAudience guideAudience(String key) {
        access.requireManager();
        guideKind(key);
        int basic = 0;
        int premium = 0;
        int undecided = 0;
        List<AdminMailRepository.PreregRecipient> list = repository.winterPreregPurchaseRecipients();
        for (AdminMailRepository.PreregRecipient r : list) {
            switch (productCode(r.product()) == null ? "" : productCode(r.product())) {
                case "BASIC" -> basic++;
                case "PREMIUM" -> premium++;
                default -> undecided++;
            }
        }
        return new GuideAudience(list.size(), basic, premium, undecided);
    }

    /**
     * 저장된 할인 구매 안내 문구로 받는 사람 모두에게 보낸다. confirmCount는 화면에서 본 받는 사람 수이고 지금 수와 다르면 멈춘다.
     * 상품별로 한 번씩만 그려 같은 메일을 돌려 쓴다. 보내기 기록과 진행률은 단체 메일 목록에 함께 뜬다.
     */
    public AdminMailService.Started sendGuide(String key, Integer confirmCount) {
        AppUser manager = access.requireManager();
        return startGuide(guideKind(key), confirmCount, manager.getId());
    }

    /**
     * 1월 4일 아침 자동 발송(WinterPurchaseGuideScheduler). 이미 보냈으면 null을 돌려주고 아무것도 하지 않는다.
     * 사람이 화면에서 확인하는 단계가 없으니 받는 사람 수는 지금 수를 그대로 쓰고, 보낸 사람(created_by)은 비워 둔다.
     */
    public AdminMailService.Started sendGuideAutomatically() {
        if (repository.campaignSent(MailAudience.WINTER_PREREG_PURCHASE)) return null;
        return startGuide(SystemMail.WINTER_PURCHASE_GUIDE, null, null);
    }

    /** confirmCount가 null이면 지금 받는 사람 수로 확인한다(자동 발송). managerId가 null이면 시스템이 보낸 것. */
    private AdminMailService.Started startGuide(SystemMail kind, Integer confirmCount, UUID managerId) {
        // 같은 분께 광고 메일이 두 번 가지 않게 한 번만 보낸다. 화면을 새로 열어도 서버에서 막는다.
        if (repository.campaignSent(MailAudience.WINTER_PREREG_PURCHASE)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "할인 구매 안내는 이미 보냈어요. 단체 메일 목록에서 결과를 확인해 주세요.", 409);
        }
        Map<String, AdminMailService.Prepared> byProduct = new HashMap<>();
        List<AdminMailService.Prepared> mails = new ArrayList<>();
        String firstSubject = null;
        String firstText = null;
        for (AdminMailRepository.PreregRecipient r : repository.winterPreregPurchaseRecipients()) {
            String code = productCode(r.product());
            AdminMailService.Prepared made = byProduct.computeIfAbsent(code == null ? "" : code, c -> {
                Map<String, String> values = guideValues(code);
                values.put("수신거부", OPT_OUT_PLACEHOLDER);
                SystemMailTemplates.HtmlMail mail = templates.renderHtml(kind, values, code, true);
                return new AdminMailService.Prepared(null, new AdminMailRenderer.Rendered(adSubject(kind, mail.text().subject()),
                        adText(kind, mail.text().body()), mail.html().html()), mail.html().inline());
            });
            // 받는 사람마다 그 신청에만 통하는 수신 거부 링크로 바꾼다. 로그인하지 않은 비회원도 누르면 바로 꺼진다.
            AdminMailRenderer.Rendered personal = withOptOut(made.mail(), optOutUrl(r));
            if (firstSubject == null) {
                firstSubject = personal.subject();
                firstText = made.mail().text().replace(OPT_OUT_PLACEHOLDER, webBaseUrl + "/winter?view=me");
            }
            mails.add(new AdminMailService.Prepared(r.email(), personal, made.inline()));
        }
        String subject = firstSubject == null ? kind.defaultSubject() : firstSubject;
        return campaigns.startPrepared(MailAudience.WINTER_PREREG_PURCHASE, subject, firstText == null ? "" : firstText,
                mails, confirmCount == null ? mails.size() : confirmCount, managerId);
    }

    /** 한 사람의 수신 거부 주소. 서명 키가 없거나 신청 id를 모르면 사전 신청 내역 주소다. */
    String optOutUrl(AdminMailRepository.PreregRecipient r) {
        if (optOut == null || r.id() == null) return webBaseUrl + "/winter?view=me";
        return optOut.unsubscribeUrl(MailOptOut.Purpose.PREREG_MAIL, r.id());
    }

    static AdminMailRenderer.Rendered withOptOut(AdminMailRenderer.Rendered mail, String url) {
        return new AdminMailRenderer.Rendered(mail.subject(), mail.text().replace(OPT_OUT_PLACEHOLDER, url),
                mail.html().replace(OPT_OUT_PLACEHOLDER, url));
    }

    /** 할인 구매 안내의 자리표시 값. 상품을 안 골랐으면 두 가격을 다 쓴다. */
    Map<String, String> guideValues(String code) {
        SystemMailSlots.Product p = SystemMailSlots.product(code);
        Map<String, String> v = new LinkedHashMap<>();
        v.put("가격", p == null ? "기본형 " + SystemMailSlots.BASIC.sale() + "·프리미엄 " + SystemMailSlots.PREMIUM.sale() : p.sale());
        v.put("상품", p == null ? "기본형·프리미엄" : p.name());
        v.put("링크", webBaseUrl + "/winter/order");
        v.put("수신거부", webBaseUrl + "/winter?view=me");
        return v;
    }

    /** 미리보기·시험 메일용 견본 값. 상품을 고르면 그 상품에 맞는 값으로 바꾼다. */
    Map<String, String> samples(SystemMail kind, String code) {
        Map<String, String> v = new LinkedHashMap<>(kind.samples());
        SystemMailSlots.Product p = SystemMailSlots.product(code);
        if (kind == SystemMail.WINTER_PURCHASE_GUIDE) {
            v.putAll(guideValues(code));
        } else if (kind == SystemMail.WINTER_ORDER_PAID && p != null) {
            boolean premium = p == SystemMailSlots.PREMIUM;
            v.put("상품", p.name());
            v.put("금액", p.sale());
            v.put("할인", "−" + p.discount());
            v.put("구성", premium ? "아이 한 명의 맞춤 PDF와 실물 모험책 1권도 드려요." : "실물책은 포함되지 않아요.");
            v.put("실물책", premium ? "지우 · 1권" : "");
        }
        return v;
    }

    /** 광고 메일(할인 구매 안내)은 제목 앞에 (광고)를 붙인다. 정보통신망법 제50조. */
    static String adSubject(SystemMail kind, String subject) {
        return kind == SystemMail.WINTER_PURCHASE_GUIDE ? AdminMailRenderer.AD_PREFIX + subject : subject;
    }

    /** 광고 메일의 글자 본문 끝에 수신 동의 안내와 보내는 곳을 붙인다. HTML은 푸터에 이미 있다. */
    static String adText(SystemMail kind, String text) {
        return kind == SystemMail.WINTER_PURCHASE_GUIDE
                ? text + "\n\n----\n" + AdminMailRenderer.WINTER_PREREG_FOOTER + "\n" + AdminMailRenderer.SENDER_LINE
                : text;
    }

    private static String productCode(String product) {
        SystemMailSlots.Product p = SystemMailSlots.product(product);
        return p == null ? null : p.code();
    }

    private static SystemMail guideKind(String key) {
        SystemMail kind = kind(key);
        if (kind != SystemMail.WINTER_PURCHASE_GUIDE) throw invalid("이 메일은 한 번에 보내기를 쓰지 않아요.");
        return kind;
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
