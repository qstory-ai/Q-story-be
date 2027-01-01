package com.qstory.backend.winterprereg;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.service.EmailVerificationMailer;
import com.qstory.backend.identity.service.EmailVerificationService;
import com.qstory.backend.identity.util.AuthValidator;
import com.qstory.backend.mailoptout.MailOptOut;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 겨울방학 그림책 모험대 1기 사전신청(187).
 *
 * <ul>
 *   <li>회원 - 로그인한 계정의 이메일로 신청한다. 신청은 계정에 바로 이어진다.</li>
 *   <li>비회원 - 이메일 인증 코드로 받은 토큰을 꼭 써야 한다(EmailVerificationService.consumeStrict). 이미 가입된 이메일이어도
 *       받는다(이 브라우저에 로그인하지 않은 기존 회원). 나중에 같은 이메일로 가입하거나 로그인하면 GET /me가 계정에 이어 붙인다.</li>
 *   <li>이미 신청했으면 새로 만들지 않고 그 신청을 돌려준다(created=false). 취소하면 다시 신청할 수 있고 새 행이 생긴다.</li>
 * </ul>
 *
 * <p>신청 기간은 qstory.winter-prereg.opens-at, closes-at이다. 새로 신청하면 확인 메일을 accountMailExecutor에서 보낸다.
 * 응답은 메일을 기다리지 않고, 실패하면 받는 주소 없이 신청 id만 로그에 남긴다.
 */
@Service
public class WinterPreregService {

    private static final Logger log = LoggerFactory.getLogger(WinterPreregService.class);
    public static final String EVENT_CODE = "winter-2027-1";
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final Set<String> PRODUCTS = Set.of("BASIC", "PREMIUM", "UNDECIDED");
    static final int MAX_TAG_LENGTH = 80;
    static final int SEND_TRIES = 2;
    private static final Pattern TAG_DISALLOWED = Pattern.compile("[^0-9A-Za-z가-힣._-]");
    static final String PARENT_ONLY_MESSAGE = "사전신청은 보호자 계정에서만 할 수 있어요.";

    private final WinterPreregRepository repository;
    private final AppUserRepository users;
    private final EmailVerificationService verification;
    private final EmailVerificationMailer mailer;
    private final TransactionTemplate tx;
    private final Executor mailExecutor;
    private final Instant opensAt;
    private final Instant closesAt;
    private final Clock clock;
    /** 비회원 조회 뒤 취소·메일 끄기에 쓰는 열쇠. 없으면(테스트) 조회가 열쇠를 주지 않는다. */
    private MailOptOut optOut;

    @Autowired
    public WinterPreregService(WinterPreregRepository repository, AppUserRepository users,
            EmailVerificationService verification, EmailVerificationMailer mailer, PlatformTransactionManager txManager,
            @Qualifier("accountMailExecutor") Executor mailExecutor,
            @Value("${qstory.winter-prereg.opens-at:2026-12-28T00:00:00+09:00}") String opensAt,
            @Value("${qstory.winter-prereg.closes-at:2027-01-04T00:00:00+09:00}") String closesAt) {
        this(repository, users, verification, mailer, txManager, mailExecutor, opensAt, closesAt, Clock.systemUTC());
    }

    // 앱에는 Clock 빈이 없다. 테스트만 시계를 넣는다(AcquisitionService와 같은 모양).
    WinterPreregService(WinterPreregRepository repository, AppUserRepository users,
            EmailVerificationService verification, EmailVerificationMailer mailer, PlatformTransactionManager txManager,
            Executor mailExecutor, String opensAt, String closesAt, Clock clock) {
        this.repository = repository;
        this.users = users;
        this.verification = verification;
        this.mailer = mailer;
        this.tx = new TransactionTemplate(txManager);
        this.mailExecutor = mailExecutor;
        this.opensAt = OffsetDateTime.parse(opensAt.trim()).toInstant();
        this.closesAt = OffsetDateTime.parse(closesAt.trim()).toInstant();
        this.clock = clock;
    }

    @Autowired(required = false)
    void setOptOut(MailOptOut optOut) {
        this.optOut = optOut;
    }

    public WinterPreregDtos.Status status() {
        return new WinterPreregDtos.Status(EVENT_CODE, isOpen(clock.instant()), kst(opensAt), kst(closesAt),
                verification.mailAvailable());
    }

    /** 내 신청. 계정 id로 먼저 찾고, 없으면 계정 이메일로 찾는다. 이메일로 찾은 비회원 신청은 이 계정에 이어 붙인다. */
    public WinterPreregDtos.Mine mine(UUID userId) {
        AppUser user = requireUser(userId);
        // 보호자 계정만 신청할 수 있다. 다른 역할은 같은 이메일의 비회원 신청이 있어도 이어 붙이지 않는다.
        if (user.getRole() != Role.PARENT) return new WinterPreregDtos.Mine(false, null);
        String email = accountEmail(user);
        WinterPrereg row = tx.execute(status -> {
            WinterPrereg found = findActive(userId, email).orElse(null);
            if (found != null) linkIfGuest(found, userId);
            return found;
        });
        return new WinterPreregDtos.Mine(row != null, row == null ? null : view(row));
    }

    public WinterPreregDtos.SubmitResult applyMember(UUID userId, WinterPreregDtos.MemberRequest request) {
        WinterPreregDtos.MemberRequest in = request == null
                ? new WinterPreregDtos.MemberRequest(null, null, null, null, null) : request;
        Instant now = clock.instant();
        requireOpen(now);
        requirePrivacy(in.privacyAgreed());
        String product = product(in.product());
        AppUser user = requireUser(userId);
        if (user.getRole() != Role.PARENT) {
            throw ApiException.contractError(ErrorCode.FORBIDDEN, PARENT_ONLY_MESSAGE, 403);
        }
        String email = accountEmail(user);
        if (email == null) {
            throw ApiException.contractError(ErrorCode.WINTER_PREREG_EMAIL_MISSING,
                    "계정에 이메일이 없어 사전신청을 할 수 없어요. 비회원 신청에서 이메일을 인증해 주세요.");
        }
        Draft draft = new Draft(email, userId, product, Boolean.TRUE.equals(in.purchaseMailOptIn()), tag(in.entryFrom()),
                tag(in.utmSource()), now);
        return submit(draft, () -> {
            Optional<WinterPrereg> existing = findActive(userId, email);
            existing.ifPresent(row -> linkIfGuest(row, userId));
            return existing;
        });
    }

    public WinterPreregDtos.SubmitResult applyGuest(WinterPreregDtos.GuestRequest request) {
        WinterPreregDtos.GuestRequest in = request == null
                ? new WinterPreregDtos.GuestRequest(null, null, null, null, null, null, null) : request;
        Instant now = clock.instant();
        requireOpen(now);
        requirePrivacy(in.privacyAgreed());
        String product = product(in.product());
        if (!AuthValidator.isValidEmail(in.email())) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "올바른 이메일 주소를 입력해 주세요.");
        }
        String email = in.email().trim().toLowerCase(Locale.ROOT);
        Draft draft = new Draft(email, null, product, Boolean.TRUE.equals(in.purchaseMailOptIn()), tag(in.entryFrom()),
                tag(in.utmSource()), now);
        // 토큰을 먼저 쓴다. 그래야 인증하지 않은 사람이 남의 이메일로 신청 내역을 들여다볼 수 없다.
        // 이미 신청한 이메일이어도 토큰은 쓰인 채로 끝난다(신청 내역만 돌려준다).
        return submit(draft, () -> {
            verification.consumeStrict(email, in.verificationToken());
            return repository.findFirstByEventCodeAndEmailAndCanceledAtIsNull(EVENT_CODE, email);
        });
    }

    /**
     * 비회원 신청 내역 찾기(피그마 PRE-15). 인증 코드로 받은 토큰을 먼저 쓰고, 그 이메일의 신청을 돌려준다.
     * 인증하지 않으면 신청이 있는지조차 알려 주지 않는다. 신청 기간이 끝나도 조회할 수 있다.
     */
    public WinterPreregDtos.GuestLookup lookupGuest(WinterPreregDtos.GuestLookupRequest request) {
        WinterPreregDtos.GuestLookupRequest in = request == null
                ? new WinterPreregDtos.GuestLookupRequest(null, null) : request;
        if (!AuthValidator.isValidEmail(in.email())) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "올바른 이메일 주소를 입력해 주세요.");
        }
        String email = in.email().trim().toLowerCase(Locale.ROOT);
        verification.consumeStrict(email, in.verificationToken());
        WinterPrereg row = repository.findFirstByEventCodeAndEmailAndCanceledAtIsNull(EVENT_CODE, email).orElse(null);
        log.info("winter-prereg.guest-lookup found={}", row != null);
        // 찾은 신청에만 쓰는 30분짜리 열쇠. 이 열쇠로 그 신청을 취소하거나 구매 안내 메일을 끌 수 있다.
        String key = row == null || optOut == null ? null : optOut.sign(MailOptOut.Purpose.GUEST_PREREG, row.getId());
        return new WinterPreregDtos.GuestLookup(row != null, row == null ? null : view(row), key,
                key == null ? null : kst(clock.instant().plus(MailOptOut.Purpose.GUEST_PREREG.ttl())));
    }

    /**
     * 비회원이 조회 뒤 받은 열쇠로 구매 안내 메일을 끄거나 다시 켠다(2027-01-01). 신청과 할인 자격은 그대로다.
     * 열쇠가 틀리거나 30분이 지났으면 400이다. 그 사이 신청이 취소됐으면 404다.
     */
    public WinterPreregDtos.Mine guestUpdateMail(WinterPreregDtos.GuestMailRequest request) {
        if (request == null || request.purchaseMailOptIn() == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "purchaseMailOptIn 값을 보내 주세요.");
        }
        UUID id = requireGuestKey(request.guestKey());
        boolean optIn = request.purchaseMailOptIn();
        Instant now = clock.instant();
        WinterPrereg row = tx.execute(status -> {
            WinterPrereg found = activeById(id);
            if (found != null) changeMail(found, optIn, now, "guest");
            return found;
        });
        if (row == null) {
            throw ApiException.contractError(ErrorCode.NOT_FOUND, "사전 신청 내역이 없어요.", 404);
        }
        return new WinterPreregDtos.Mine(true, view(row));
    }

    /** 비회원이 조회 뒤 받은 열쇠로 그 신청을 취소한다. 이미 취소됐어도 조용히 끝난다. 열쇠가 틀리면 400이다. */
    public void guestCancel(WinterPreregDtos.GuestKeyRequest request) {
        UUID id = requireGuestKey(request == null ? null : request.guestKey());
        Instant now = clock.instant();
        tx.executeWithoutResult(status -> {
            WinterPrereg found = activeById(id);
            if (found == null) return;
            found.setCanceledAt(now);
            repository.save(found);
            log.info("winter-prereg.canceled id={} by=guest", found.getId());
        });
    }

    /**
     * 메일 맨 아래 수신 거부 링크(MailOptOut.Purpose.PREREG_MAIL)에서 부른다. 그 신청의 구매 안내 메일만 끈다.
     * 신청과 할인 자격은 그대로다. 취소했거나 없는 신청이면 false(더 보낼 메일이 없다).
     */
    public boolean turnOffMailFromLink(UUID id) {
        Instant now = clock.instant();
        Boolean done = tx.execute(status -> {
            WinterPrereg found = activeById(id);
            if (found == null) return false;
            changeMail(found, false, now, "mail-link");
            return true;
        });
        return Boolean.TRUE.equals(done);
    }

    private UUID requireGuestKey(String key) {
        if (optOut == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "확인 시간이 지났어요. 이메일 인증을 다시 해 주세요.");
        }
        return optOut.verify(key, MailOptOut.Purpose.GUEST_PREREG).orElseThrow(() -> ApiException.contractError(
                ErrorCode.VALIDATION_FAILED, "확인 시간이 지났어요. 이메일 인증을 다시 해 주세요."));
    }

    private WinterPrereg activeById(UUID id) {
        return repository.findById(id)
                .filter(row -> row.getCanceledAt() == null && EVENT_CODE.equals(row.getEventCode()))
                .orElse(null);
    }

    /** 구매 안내 메일 수신을 바꾼다. 켠 시각이 동의 기록이고, 끄면 동의를 거둔 것이니 비운다. */
    private void changeMail(WinterPrereg row, boolean optIn, Instant now, String by) {
        if (row.isPurchaseMailOptIn() == optIn) return;
        row.setPurchaseMailOptIn(optIn);
        row.setPurchaseMailOptInAt(optIn ? now : null);
        repository.save(row);
        log.info("winter-prereg.mail-changed id={} optIn={} by={}", row.getId(), optIn, by);
    }

    /**
     * 1월 4일 할인 구매 안내 메일을 받을지 바꾼다. 신청 기간이 끝나도 바꿀 수 있다(안내 메일은 마감 뒤에 나간다).
     * 메일을 끊어도 사전 신청과 할인 자격은 그대로다. 입금 안내·승인 안내 같은 주문 메일은 이 값과 상관없이 보낸다.
     * 보호자 계정만 부를 수 있고, 신청이 없으면 404다.
     */
    public WinterPreregDtos.Mine updatePurchaseMail(UUID userId, WinterPreregDtos.MailRequest request) {
        if (request == null || request.purchaseMailOptIn() == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "purchaseMailOptIn 값을 보내 주세요.");
        }
        AppUser user = requireUser(userId);
        if (user.getRole() != Role.PARENT) {
            throw ApiException.contractError(ErrorCode.FORBIDDEN, PARENT_ONLY_MESSAGE, 403);
        }
        String email = accountEmail(user);
        boolean optIn = request.purchaseMailOptIn();
        Instant now = clock.instant();
        WinterPrereg row = tx.execute(status -> {
            WinterPrereg found = findActive(userId, email).orElse(null);
            if (found == null) return null;
            linkIfGuest(found, userId);
            changeMail(found, optIn, now, "member");
            return found;
        });
        if (row == null) {
            throw ApiException.contractError(ErrorCode.NOT_FOUND, "사전 신청 내역이 없어요.", 404);
        }
        return new WinterPreregDtos.Mine(true, view(row));
    }

    /** 내 신청을 취소한다. 신청이 없어도 조용히 끝난다. 취소하면 다시 신청할 수 있다. */
    public void cancel(UUID userId) {
        AppUser user = requireUser(userId);
        String email = accountEmail(user);
        Instant now = clock.instant();
        tx.executeWithoutResult(status -> {
            List<WinterPrereg> rows = new ArrayList<>(
                    repository.findByEventCodeAndUserIdAndCanceledAtIsNullOrderByCreatedAtDesc(EVENT_CODE, userId));
            if (email != null) {
                repository.findFirstByEventCodeAndEmailAndCanceledAtIsNull(EVENT_CODE, email)
                        .filter(row -> rows.stream().noneMatch(r -> r.getId().equals(row.getId())))
                        .ifPresent(rows::add);
            }
            for (WinterPrereg row : rows) {
                row.setCanceledAt(now);
                repository.save(row);
                log.info("winter-prereg.canceled id={}", row.getId());
            }
        });
    }

    private record Draft(String email, UUID userId, String product, boolean purchaseMailOptIn, String entryFrom,
                         String utmSource, Instant now) {}

    /**
     * 한 트랜잭션에서 이미 한 신청을 찾고(lookup), 없으면 새로 만든다. 같은 이메일로 동시에 들어와 유일 인덱스에 걸리면
     * 그 트랜잭션은 되돌리고, 먼저 들어간 신청을 created=false로 돌려준다.
     */
    private WinterPreregDtos.SubmitResult submit(Draft draft, java.util.function.Supplier<Optional<WinterPrereg>> lookup) {
        WinterPreregDtos.SubmitResult result;
        WinterPrereg[] created = new WinterPrereg[1];
        try {
            result = tx.execute(status -> {
                Optional<WinterPrereg> existing = lookup.get();
                if (existing.isPresent()) return new WinterPreregDtos.SubmitResult(false, view(existing.get()));
                WinterPrereg row = newRow(draft);
                repository.saveAndFlush(row);
                created[0] = row;
                return new WinterPreregDtos.SubmitResult(true, view(row));
            });
        } catch (DataIntegrityViolationException raced) {
            WinterPrereg existing = tx.execute(status ->
                    repository.findFirstByEventCodeAndEmailAndCanceledAtIsNull(EVENT_CODE, draft.email()).orElse(null));
            if (existing == null) throw raced;
            return new WinterPreregDtos.SubmitResult(false, view(existing));
        }
        if (created[0] != null) {
            log.info("winter-prereg.created id={} member={} product={} optIn={}", created[0].getId(),
                    created[0].getUserId() != null, created[0].getProduct(), created[0].isPurchaseMailOptIn());
            sendConfirmation(created[0]);
        }
        return result;
    }

    private static WinterPrereg newRow(Draft draft) {
        WinterPrereg row = new WinterPrereg();
        row.setId(UUID.randomUUID());
        row.setEventCode(EVENT_CODE);
        row.setEmail(draft.email());
        row.setUserId(draft.userId());
        row.setProduct(draft.product());
        row.setPrivacyAgreedAt(draft.now());
        row.setPurchaseMailOptIn(draft.purchaseMailOptIn());
        row.setPurchaseMailOptInAt(draft.purchaseMailOptIn() ? draft.now() : null);
        row.setEntryFrom(draft.entryFrom());
        row.setUtmSource(draft.utmSource());
        row.setCreatedAt(draft.now());
        return row;
    }

    /** 신청 확인 메일. 메일 풀에서 보내고 두 번까지 시도한다. 받는 주소는 로그에 남기지 않는다. */
    void sendConfirmation(WinterPrereg row) {
        UUID id = row.getId();
        String to = row.getEmail();
        boolean optIn = row.isPurchaseMailOptIn();
        String product = row.getProduct();
        boolean member = row.getUserId() != null;
        if (!mailer.available()) {
            log.warn("winter-prereg.confirmation-skipped id={} reason=mail-unavailable", id);
            return;
        }
        // QA 공용 계정(loginId@qstory.invalid)처럼 받을 수 없는 주소로는 보내지 않는다. 반송이 쌓이면 발송 평판이 떨어진다.
        if (to.endsWith(".invalid")) {
            log.info("winter-prereg.confirmation-skipped id={} reason=invalid-domain", id);
            return;
        }
        try {
            mailExecutor.execute(() -> deliverConfirmation(id, to, product, optIn, member));
        } catch (RejectedExecutionException full) {
            log.warn("winter-prereg.confirmation-failed id={} reason=queue-full", id);
        }
    }

    /**
     * 보내기만 다시 시도한다. 보낸 시각 기록은 따로 한 번만 한다. 기록이 실패해도 메일을 다시 보내지 않는다
     * (같은 안내가 두 번 가지 않게).
     */
    void deliverConfirmation(UUID id, String to, String product, boolean optIn, boolean member) {
        boolean sent = false;
        for (int attempt = 1; attempt <= SEND_TRIES && !sent; attempt++) {
            try {
                mailer.sendWinterPreregConfirmed(to, product, optIn, member);
                sent = true;
                log.info("winter-prereg.confirmation-sent id={} attempt={}", id, attempt);
            } catch (Exception error) {
                log.warn("winter-prereg.confirmation-failed id={} attempt={} reason={}", id, attempt,
                        error.getClass().getSimpleName());
            }
        }
        if (!sent) return;
        try {
            repository.markConfirmationSent(id, clock.instant());
        } catch (RuntimeException error) {
            log.warn("winter-prereg.confirmation-mark-failed id={} reason={}", id, error.getClass().getSimpleName());
        }
    }

    private Optional<WinterPrereg> findActive(UUID userId, String email) {
        List<WinterPrereg> mine = repository.findByEventCodeAndUserIdAndCanceledAtIsNullOrderByCreatedAtDesc(EVENT_CODE, userId);
        if (!mine.isEmpty()) return Optional.of(mine.get(0));
        if (email == null) return Optional.empty();
        return repository.findFirstByEventCodeAndEmailAndCanceledAtIsNull(EVENT_CODE, email);
    }

    /** 비회원 신청이면 이 계정에 이어 붙인다. 이미 다른 계정에 이어진 신청은 건드리지 않는다. */
    private void linkIfGuest(WinterPrereg row, UUID userId) {
        if (row.getUserId() != null) return;
        row.setUserId(userId);
        repository.save(row);
        log.info("winter-prereg.linked id={}", row.getId());
    }

    boolean isOpen(Instant now) {
        return !now.isBefore(opensAt) && now.isBefore(closesAt);
    }

    private void requireOpen(Instant now) {
        if (now.isBefore(opensAt)) {
            ZonedDateTime at = opensAt.atZone(KST);
            throw ApiException.contractError(ErrorCode.WINTER_PREREG_CLOSED,
                    "사전신청은 " + at.getMonthValue() + "월 " + at.getDayOfMonth() + "일 " + at.getHour() + "시에 열려요.");
        }
        if (!now.isBefore(closesAt)) {
            // 사전 신청은 1월 3일에 끝나고 구매는 1월 11일까지 일반가로 열려 있다(12-29 피그마 PRE-13).
            throw ApiException.contractError(ErrorCode.WINTER_PREREG_CLOSED,
                    "사전 신청이 끝났어요. 1월 이용권은 1월 11일까지 일반가로 구매할 수 있어요.");
        }
    }

    private static void requirePrivacy(Boolean agreed) {
        if (!Boolean.TRUE.equals(agreed)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "개인정보 수집·이용에 동의해 주세요.");
        }
    }

    static String product(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!PRODUCTS.contains(value)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "상품은 BASIC, PREMIUM, UNDECIDED 중 하나예요.");
        }
        return value;
    }

    /** 유입 경로·utm 이름. 영문·숫자·한글과 - _ . 만 남기고 80자로 자른다(AcquisitionService와 같은 규칙). */
    public static String tag(String raw) {
        if (raw == null) return null;
        String cleaned = TAG_DISALLOWED.matcher(raw.trim()).replaceAll("");
        if (cleaned.length() > MAX_TAG_LENGTH) cleaned = cleaned.substring(0, MAX_TAG_LENGTH);
        return cleaned.isEmpty() ? null : cleaned.toLowerCase(Locale.ROOT);
    }

    private AppUser requireUser(UUID userId) {
        return users.findById(userId)
                .filter(user -> user.getDeletedAt() == null)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.UNAUTHENTICATED, "로그인이 필요해요.", 401));
    }

    /** 계정 이메일(소문자). email 칸이 비었으면 이메일 모양의 아이디를 쓴다. 둘 다 없으면 null. */
    public static String accountEmail(AppUser user) {
        String email = user.getEmail();
        if (!AuthValidator.isValidEmail(email)) email = user.getLoginId();
        if (!AuthValidator.isValidEmail(email)) return null;
        return email.trim().toLowerCase(Locale.ROOT);
    }

    static OffsetDateTime kst(Instant at) {
        return at.atZone(KST).toOffsetDateTime();
    }

    static WinterPreregDtos.Application view(WinterPrereg row) {
        return new WinterPreregDtos.Application(row.getId(), row.getEventCode(), row.getEmail(), row.getProduct(),
                row.isPurchaseMailOptIn(), kst(row.getCreatedAt()), row.getUserId() != null);
    }
}
