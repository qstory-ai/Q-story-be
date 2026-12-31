package com.qstory.backend.winterorder;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.winterprereg.WinterPreregDtos;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 겨울방학 그림책 모험대 1기 구매(189). 결제는 계좌이체만 받는다.
 *
 * <ul>
 *   <li>보호자가 주문하면 입금 대기(PENDING)다. 입금 기한은 주문 시각부터 deposit-hours(기본 24시간)다.</li>
 *   <li>관리자가 통장을 보고 입금 확인을 누르면 PAID가 되고 이용권이 열린다. 입금 대기 주문이 기한을 넘기면 5분마다 도는
 *       정리 작업이 EXPIRED로 바꾼다. 보호자가 내 주문을 볼 때도 그 자리에서 바꾼다.</li>
 *   <li>상품은 기본형(BASIC)과 프리미엄(PREMIUM)이다. 주문 본문 product가 없으면 기본형이다.</li>
 *   <li>사전신청한 계정(WinterPreregService.mine)이면 상품마다 정한 discount만큼 깎는다. 금액은 주문할 때 값을 남긴다.</li>
 *   <li>반은 주문 시각으로 정한다. encore-from 전이면 정규반, 그 뒤면 앵콜반이다. 반은 기록으로만 남는다. 1기는 반을 나누지 않기로 해서(2026-12-28) 기본값을 판매 마감(1월 12일 0시)으로 두어 모두 정규반이다.</li>
 *   <li>이용 기간은 가정마다 다르다(WinterAdventure). 입금을 확인한 날이 1일 차이고 그날부터 한 달 동안 쓴다. regular-starts-on
 *       (기본 1월 4일) 전에 확인하면 그날이 1일 차다. 주문할 때 적어 두는 기간은 오늘 확인한다고 쳤을 때의 미리보기다.</li>
 *   <li>주문 기간은 opens-at ~ closes-at이다. 1기는 12월 28일부터 1월 11일까지다. 사전 신청은 1월 3일에 끝난다. QA 테스트 계정은 기간과 상관없이 주문할 수 있다(dev QA용).</li>
 * </ul>
 *
 * <p>입금 계좌는 서버 설정 QSTORY_WINTER_BANK_NAME, _ACCOUNT, _HOLDER다. 비어 있으면 주문은 받되 계좌 대신 준비 중으로 보인다.
 */
@Service
public class WinterOrderService {

    private static final Logger log = LoggerFactory.getLogger(WinterOrderService.class);
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final String PRODUCT = "BASIC";
    static final String PREMIUM = "PREMIUM";
    static final int MAX_TEXT = 100;
    static final int ADMIN_PAGE_SIZE = 50;
    static final String PARENT_ONLY = "그림책 모험대는 보호자 계정에서 구매할 수 있어요.";
    static final int MAX_SHIP_NAME = 40;
    static final int MAX_SHIP_ADDRESS = 200;
    static final int MAX_SHIP_ADDRESS_DETAIL = 100;
    /** 환불 요청 사유(195). DB check와 같다. */
    static final List<String> REFUND_REASONS = List.of("SCHEDULE", "NOT_INTERESTED", "HARD_TO_USE", "OTHER");
    /** 배송지를 적거나 고칠 수 있는 상태. 환불 요청 뒤에는 막는다. */
    static final java.util.Set<WinterOrderStatus> SHIPPING_EDITABLE =
            java.util.Set.of(WinterOrderStatus.PENDING, WinterOrderStatus.CHECKING, WinterOrderStatus.PAID);

    /** 인쇄를 시작한 뒤의 모험책 단계(202). 이때는 배송지를 화면에서 못 바꾼다. */
    static final java.util.Set<String> BOOK_LOCKED = java.util.Set.of("PRINTING", "SHIPPING");
    static final int MAX_PROOF_NOTE = 1000;
    static final int MAX_PROOF_PAGES = 40;
    static final int MAX_PROOF_LABEL = 60;
    static final int MAX_PROOF_URL = 1000;

    /** 다듬은 배송지. phone은 숫자만, addressDetail은 없으면 null이다. */
    record Shipping(String name, String phone, String zip, String address, String addressDetail) {}

    public record Settings(Instant opensAt, Instant closesAt, Instant encoreFrom, LocalDate regularStartsOn,
                           LocalDate regularEndsOn, LocalDate encoreStartsOn, LocalDate encoreEndsOn, int listPrice,
                           int preregDiscount, int depositHours, String bankName, String bankAccount, String bankHolder,
                           int premiumListPrice, int premiumPreregDiscount) {

        int listPrice(String product) {
            return PREMIUM.equals(product) ? premiumListPrice : listPrice;
        }

        int preregDiscount(String product) {
            return PREMIUM.equals(product) ? premiumPreregDiscount : preregDiscount;
        }

        boolean bankReady() {
            return !bankName.isBlank() && !bankAccount.isBlank() && !bankHolder.isBlank();
        }
    }

    private final WinterOrderRepository repository;
    private final AppUserRepository users;
    private final ChildRepository children;
    private final WinterPreregService prereg;
    private final QaAccessService access;
    private final WinterOrderMailer mailer;
    private final WinterAdventureService adventure;
    private final NotificationPublisher notifications;
    private final TransactionTemplate tx;
    private final Settings settings;
    private final Clock clock;

    @Autowired
    public WinterOrderService(WinterOrderRepository repository, AppUserRepository users, ChildRepository children,
            WinterPreregService prereg,
            QaAccessService access, WinterOrderMailer mailer, WinterAdventureService adventure,
            NotificationPublisher notifications, PlatformTransactionManager txManager,
            @Value("${qstory.winter-order.opens-at:2026-12-28T00:00:00+09:00}") String opensAt,
            @Value("${qstory.winter-order.closes-at:2027-01-12T00:00:00+09:00}") String closesAt,
            @Value("${qstory.winter-order.encore-from:2027-01-12T00:00:00+09:00}") String encoreFrom,
            @Value("${qstory.winter-order.regular-starts-on:2027-01-04}") String regularStartsOn,
            @Value("${qstory.winter-order.regular-ends-on:2027-02-03}") String regularEndsOn,
            @Value("${qstory.winter-order.encore-starts-on:2027-01-11}") String encoreStartsOn,
            @Value("${qstory.winter-order.encore-ends-on:2027-02-10}") String encoreEndsOn,
            @Value("${qstory.winter-order.list-price:24900}") int listPrice,
            @Value("${qstory.winter-order.prereg-discount:5000}") int preregDiscount,
            @Value("${qstory.winter-order.deposit-hours:24}") int depositHours,
            @Value("${qstory.winter-order.bank-name:}") String bankName,
            @Value("${qstory.winter-order.bank-account:}") String bankAccount,
            @Value("${qstory.winter-order.bank-holder:}") String bankHolder,
            @Value("${qstory.winter-order.premium-list-price:59900}") int premiumListPrice,
            @Value("${qstory.winter-order.premium-prereg-discount:10000}") int premiumPreregDiscount) {
        this(repository, users, children, prereg, access, mailer, adventure, notifications, txManager, new Settings(
                OffsetDateTime.parse(opensAt.trim()).toInstant(), OffsetDateTime.parse(closesAt.trim()).toInstant(),
                OffsetDateTime.parse(encoreFrom.trim()).toInstant(), LocalDate.parse(regularStartsOn.trim()),
                LocalDate.parse(regularEndsOn.trim()), LocalDate.parse(encoreStartsOn.trim()),
                LocalDate.parse(encoreEndsOn.trim()), listPrice, preregDiscount, depositHours,
                bankName.trim(), bankAccount.trim(), bankHolder.trim(), premiumListPrice, premiumPreregDiscount),
                Clock.systemUTC());
    }

    WinterOrderService(WinterOrderRepository repository, AppUserRepository users, ChildRepository children,
            WinterPreregService prereg,
            QaAccessService access, WinterOrderMailer mailer, WinterAdventureService adventure,
            NotificationPublisher notifications, PlatformTransactionManager txManager, Settings settings, Clock clock) {
        this.adventure = adventure;
        this.notifications = notifications;
        this.repository = repository;
        this.users = users;
        this.children = children;
        this.prereg = prereg;
        this.access = access;
        this.mailer = mailer;
        this.tx = new TransactionTemplate(txManager);
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * 이용권이 열렸다고 웹 안 알림(종 모양)으로 알린다. 주문 화면 밖에 있던 보호자도 바로 알 수 있게 한다.
     * 주문당 한 번만 남기고(dedupKey), 알림이 실패해도 입금 확인은 그대로 끝난다. QA 계정도 받는다(메일과 달리 밖으로 나가지 않는다).
     */
    private void notifyPaid(WinterOrder order) {
        try {
            notifications.publish(order.getUserId(), PAID_NOTICE_KIND, "그림책 모험대 이용권이 열렸어요",
                    "입금을 확인했어요. 이용 기간과 첫 주 일정을 확인해 보세요.", PAID_NOTICE_HREF,
                    PAID_NOTICE_KIND + ":" + order.getId());
        } catch (RuntimeException e) {
            log.warn("winter-order.paid-notice-failed id={}", order.getId(), e);
        }
    }

    static final String PAID_NOTICE_KIND = "winter-paid";
    static final String PAID_NOTICE_HREF = "/winter?step=buy";

    // ---------------------------------------------------------------- 보호자

    public WinterOrderDtos.Quote quote(UUID userId) {
        AppUser user = requireParent(userId);
        return quote(user, clock.instant());
    }

    /** 내 가장 최근 주문. 입금 기한이 지난 입금 대기 주문은 이 자리에서 EXPIRED로 바꾼다. */
    public WinterOrderDtos.Mine mine(UUID userId) {
        AppUser user = requireParent(userId);
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder latest = latest(user.getId()).orElse(null);
            if (latest != null && overdue(latest, now)) expire(latest, now);
            return latest;
        });
        return mine(order, now);
    }

    public WinterOrderDtos.PlaceResult place(UUID userId, WinterOrderDtos.PlaceRequest request) {
        AppUser user = requireParent(userId);
        Instant now = clock.instant();
        if (!open(user, now)) throw closed(now);
        if (request == null || !Boolean.TRUE.equals(request.termsAgreed())) {
            throw invalid("이용 기간과 금액, 취소·환불 규정을 확인해 주세요.");
        }
        String product = product(request.product());
        Child bookChild = bookChild(user, product, request.childId());
        Shipping shipping = PREMIUM.equals(product) ? shipping(request.shipping()) : null;
        WinterOrderDtos.Quote quote = quote(user, now, product);
        UUID preregId = quote.preregApplied() ? preregId(user.getId()) : null;
        WinterOrder[] created = new WinterOrder[1];
        WinterOrderDtos.PlaceResult result;
        try {
            result = tx.execute(status -> {
                Optional<WinterOrder> active = repository.findFirstByEventCodeAndUserIdAndStatusIn(
                        WinterPreregService.EVENT_CODE, user.getId(), WinterOrderStatus.ACTIVE);
                if (active.isPresent()) {
                    WinterOrder existing = active.get();
                    if (overdue(existing, now)) {
                        expire(existing, now);
                    } else if (WinterOrderStatus.PASS_OPEN.contains(existing.getStatus())) {
                        throw ApiException.contractError(ErrorCode.WINTER_ORDER_EXISTS,
                                "이미 이용권이 있어요. 한 번 더 구매하지 않아도 돼요.");
                    } else {
                        return new WinterOrderDtos.PlaceResult(false, view(existing), bank());
                    }
                }
                WinterOrder row = newOrder(user, quote, product, preregId, bookChild, request, now);
                if (shipping != null) applyShipping(row, shipping, now);
                repository.saveAndFlush(row);
                created[0] = row;
                return new WinterOrderDtos.PlaceResult(true, view(row), bank());
            });
        } catch (DataIntegrityViolationException raced) {
            // 같은 계정이 동시에 두 번 눌렀다. 먼저 들어간 주문을 돌려준다.
            WinterOrder existing = tx.execute(status -> repository.findFirstByEventCodeAndUserIdAndStatusIn(
                    WinterPreregService.EVENT_CODE, user.getId(), WinterOrderStatus.ACTIVE).orElse(null));
            if (existing == null) throw raced;
            return new WinterOrderDtos.PlaceResult(false, view(existing), bank());
        }
        if (created[0] != null) {
            log.info("winter-order.created id={} orderNo={} product={} amount={} discount={} cohort={}", created[0].getId(),
                    created[0].getOrderNo(), created[0].getProduct(), created[0].getAmount(), created[0].getDiscount(), created[0].getCohort());
            if (settings.bankReady() && !user.isQaTestAccount()) mailer.sendPlaced(created[0], bankLine());
        }
        return result;
    }

    /** 입금 대기 주문을 취소한다(ORD-01). */
    public WinterOrderDtos.Mine cancel(UUID userId) {
        AppUser user = requireParent(userId);
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = lockLatest(user.getId());
            if (row == null || !WinterOrderStatus.AWAITING_DEPOSIT.contains(row.getStatus())) {
                throw state("취소할 수 있는 주문이 없어요.");
            }
            row.setStatus(WinterOrderStatus.CANCELED);
            row.setCanceledAt(now);
            row.setUpdatedAt(now);
            repository.save(row);
            log.info("winter-order.canceled id={} by=parent", row.getId());
            return row;
        });
        return mine(order, now);
    }

    /** 입금 정보 보내기(ORD-03). 입금 대기, 확인 중, 기한이 지난 주문에서 할 수 있다. */
    public WinterOrderDtos.Mine requestCheck(UUID userId, WinterOrderDtos.CheckRequest request) {
        AppUser user = requireParent(userId);
        String name = text(request == null ? null : request.depositorName());
        if (name == null) throw invalid("통장에 표시된 입금자 이름을 적어 주세요.");
        String when = text(request.depositedAt());
        String amount = text(request.amount());
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = lockLatest(user.getId());
            if (row == null || !(WinterOrderStatus.AWAITING_DEPOSIT.contains(row.getStatus())
                    || row.getStatus() == WinterOrderStatus.EXPIRED)) {
                throw state("입금 정보를 보낼 주문이 없어요.");
            }
            row.setStatus(WinterOrderStatus.CHECKING);
            row.setDepositorName(name);
            row.setDepositedAtText(when);
            row.setDepositedAmountText(amount);
            row.setCheckRequestedAt(now);
            row.setUpdatedAt(now);
            repository.saveAndFlush(row);
            log.info("winter-order.check-requested id={}", row.getId());
            return row;
        });
        return mine(order, now);
    }

    /** 환불 요청(RFD-01). 이용권은 환불이 끝날 때까지 열려 있다. 본문이 없던 예전 화면과 같이 쓴다. */
    public WinterOrderDtos.Mine requestRefund(UUID userId) {
        return requestRefund(userId, null);
    }

    /**
     * 환불 요청(RFD-01). reason은 고른 사유이고 없어도 된다. 모르는 사유면 400이다.
     * 이미 환불을 요청한 주문이면 그대로 돌려준다. 그때 사유가 비어 있었으면 이번 사유를 채운다.
     */
    public WinterOrderDtos.Mine requestRefund(UUID userId, WinterOrderDtos.RefundRequest request) {
        AppUser user = requireParent(userId);
        String reason = refundReason(request == null ? null : request.reason());
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = lockLatest(user.getId());
            if (row == null) throw state("환불을 요청할 주문이 없어요.");
            if (row.getStatus() == WinterOrderStatus.REFUND_REQUESTED) {
                if (reason != null && row.getRefundReason() == null) {
                    row.setRefundReason(reason);
                    row.setUpdatedAt(now);
                    repository.save(row);
                }
                return row;
            }
            if (row.getStatus() != WinterOrderStatus.PAID) throw state("환불을 요청할 주문이 없어요.");
            row.setStatus(WinterOrderStatus.REFUND_REQUESTED);
            row.setRefundRequestedAt(now);
            row.setRefundReason(reason);
            row.setUpdatedAt(now);
            repository.save(row);
            log.info("winter-order.refund-requested id={} reason={}", row.getId(), reason);
            return row;
        });
        return mine(order, now);
    }

    /**
     * 프리미엄 배송지를 적거나 고친다(195). 가장 최근 주문이 프리미엄이고 입금 대기, 확인 중, 결제 완료일 때만 된다.
     * 동의 시각도 이때 다시 적는다.
     */
    public WinterOrderDtos.Mine updateShipping(UUID userId, WinterOrderDtos.ShippingRequest request) {
        AppUser user = requireParent(userId);
        Shipping shipping = shipping(request);
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = lockLatest(user.getId());
            if (row == null || !PREMIUM.equals(row.getProduct())) throw state("배송지를 적을 프리미엄 주문이 없어요.");
            if (!SHIPPING_EDITABLE.contains(row.getStatus()) || overdue(row, now)) {
                throw state("지금은 배송지를 바꿀 수 없어요. 고칠 곳이 있으면 문의해 주세요.");
            }
            if (bookLocked(row)) throw state("인쇄를 시작한 뒤에는 고객지원으로 알려 주세요.");
            applyShipping(row, shipping, now);
            row.setUpdatedAt(now);
            repository.saveAndFlush(row);
            log.info("winter-order.shipping-updated id={}", row.getId());
            return row;
        });
        return mine(order, now);
    }

    /**
     * 모험책 원고를 이대로 확정한다(MY-25 '이대로 책 만들기'). 결제한 프리미엄 주문이 원고 확인 단계이고 원고가 있을 때만 된다.
     * 확정하면 단계가 PRINTING이 된다. 이미 확정했으면 그대로 돌려준다.
     */
    public WinterOrderDtos.Mine confirmBookProof(UUID userId) {
        AppUser user = requireParent(userId);
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = requireBookOrder(user.getId());
            if (row.getBookProofConfirmedAt() != null && bookLocked(row)) return row;
            if (!"PROOF".equals(row.getBookStage()) || row.getBookProofPages() == null
                    || row.getBookProofPages().isEmpty()) {
                throw state("지금은 확인할 원고가 없어요.");
            }
            row.setBookStage("PRINTING");
            row.setBookProofConfirmedAt(now);
            row.setUpdatedAt(now);
            repository.save(row);
            log.info("winter-order.book-confirmed id={}", row.getId());
            return row;
        });
        return mine(order, now);
    }

    /**
     * 모험책 원고에 고칠 곳을 보낸다(MY-25 '고칠 곳 보내기'). 원고 확인 단계일 때만 되고 단계는 EDITING으로 돌아간다.
     * 관리자는 주문 목록의 book.proofNote로 본다.
     */
    public WinterOrderDtos.Mine sendBookFix(UUID userId, WinterOrderDtos.BookFixRequest request) {
        AppUser user = requireParent(userId);
        String note = request == null || request.note() == null ? null : request.note().strip();
        if (note == null || note.isEmpty()) throw invalid("고칠 곳을 적어 주세요.");
        if (note.length() > MAX_PROOF_NOTE) throw invalid("고칠 곳은 1000자까지 적을 수 있어요.");
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = requireBookOrder(user.getId());
            if (!"PROOF".equals(row.getBookStage())) throw state("지금은 원고를 고칠 수 없어요. 고객지원으로 알려 주세요.");
            row.setBookStage("EDITING");
            row.setBookProofNote(note);
            row.setBookProofNotedAt(now);
            row.setBookProofConfirmedAt(null);
            row.setUpdatedAt(now);
            repository.save(row);
            log.info("winter-order.book-fix-requested id={}", row.getId());
            return row;
        });
        return mine(order, now);
    }

    /** Set.of는 null을 물으면 예외라 따로 본다. */
    private static boolean bookLocked(WinterOrder row) {
        return row.getBookStage() != null && BOOK_LOCKED.contains(row.getBookStage());
    }

    private WinterOrder requireBookOrder(UUID userId) {
        WinterOrder row = lockLatest(userId);
        if (row == null || !PREMIUM.equals(row.getProduct()) || row.getStatus() != WinterOrderStatus.PAID) {
            throw state("모험책을 만드는 프리미엄 주문이 없어요.");
        }
        return row;
    }

    /** 이 계정의 모험대 이용권이 지금 열려 있는지. 모험 활동 화면이 쓴다. */
    public boolean passOpen(UUID userId) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), KST);
        return latest(userId).map(order -> passOpen(order, today)).orElse(false);
    }

    // ---------------------------------------------------------------- 관리자

    public WinterOrderDtos.AdminPage adminList(WinterOrderStatus status, String query, int page) {
        access.requireManager();
        if (page < 0) throw invalid("올바른 페이지를 요청해 주세요.");
        if (query != null && query.length() > MAX_TEXT) throw invalid("검색어는 100자까지 쓸 수 있어요.");
        String q = query == null || query.isBlank() ? null : "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
        List<WinterOrder> rows = tx.execute(s -> repository.search(WinterPreregService.EVENT_CODE, status, q,
                PageRequest.of(page, ADMIN_PAGE_SIZE + 1)));
        boolean hasNext = rows.size() > ADMIN_PAGE_SIZE;
        List<WinterOrderDtos.AdminItem> items = rows.stream().limit(ADMIN_PAGE_SIZE).map(WinterOrderService::adminView)
                .toList();
        return new WinterOrderDtos.AdminPage(items, hasNext);
    }

    public WinterOrderDtos.AdminItem adminAct(UUID id, WinterOrderDtos.AdminAction request) {
        AppUser manager = access.requireManager();
        if (id == null || request == null || request.action() == null || request.expectedStatus() == null) {
            throw invalid("바꿀 주문과 처리 내용을 골라 주세요.");
        }
        String note = text(request.note());
        Instant now = clock.instant();
        boolean[] paid = new boolean[1];
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = repository.lockById(id).orElseThrow(() ->
                    ApiException.contractError(ErrorCode.NOT_FOUND, "주문을 찾을 수 없어요.", 404));
            if (row.getStatus() != request.expectedStatus()) {
                throw state("다른 관리자가 먼저 바꿨어요. 목록을 새로고침해 주세요.");
            }
            WinterOrderStatus from = row.getStatus();
            switch (request.action()) {
                case CONFIRM -> {
                    if (!(WinterOrderStatus.AWAITING_DEPOSIT.contains(from) || from == WinterOrderStatus.EXPIRED)) {
                        throw state("입금 대기, 확인 중, 기한 지난 주문만 입금 확인할 수 있어요.");
                    }
                    // 기한이 지난 뒤 입금한 주문을 확인하면 그새 같은 계정에 새 주문이 있을 수 있다.
                    if (from == WinterOrderStatus.EXPIRED && repository.findFirstByEventCodeAndUserIdAndStatusIn(
                            row.getEventCode(), row.getUserId(), WinterOrderStatus.ACTIVE).isPresent()) {
                        throw state("이 계정에 다른 주문이 있어요. 그 주문을 먼저 취소해 주세요.");
                    }
                    row.setStatus(WinterOrderStatus.PAID);
                    row.setPaidAt(now);
                    // 늦게 사도 4주를 온전히 쓴다. 입금을 확인한 날이 1일 차다.
                    LocalDate first = WinterAdventure.firstDay(LocalDate.ofInstant(now, KST), settings.regularStartsOn());
                    row.setAccessStartsOn(first);
                    row.setAccessEndsOn(WinterAdventure.lastDay(first));
                    row.setConfirmedBy(manager.getId());
                    paid[0] = true;
                }
                case CANCEL -> {
                    if (!(WinterOrderStatus.AWAITING_DEPOSIT.contains(from) || from == WinterOrderStatus.EXPIRED)) {
                        throw state("입금 전 주문만 취소할 수 있어요. 입금한 주문은 환불로 처리해 주세요.");
                    }
                    row.setStatus(WinterOrderStatus.CANCELED);
                    row.setCanceledAt(now);
                }
                case REFUND -> {
                    if (!WinterOrderStatus.PASS_OPEN.contains(from)) {
                        throw state("입금 확인된 주문만 환불 처리할 수 있어요.");
                    }
                    row.setStatus(WinterOrderStatus.REFUNDED);
                    row.setRefundedAt(now);
                }
                case SET_START -> {
                    if (!WinterOrderStatus.PASS_OPEN.contains(from)) {
                        throw state("이용권이 열린 주문만 1일 차를 바꿀 수 있어요.");
                    }
                    if (request.startsOn() == null) throw invalid("1일 차로 할 날짜를 골라 주세요.");
                    row.setAccessStartsOn(request.startsOn());
                    row.setAccessEndsOn(WinterAdventure.lastDay(request.startsOn()));
                }
                case CHANGE_PRODUCT -> {
                    if (!WinterOrderStatus.PASS_OPEN.contains(from)) {
                        throw state("이용권이 열린 주문만 상품을 바꿀 수 있어요.");
                    }
                    if (request.product() == null || request.product().isBlank()) throw invalid("바꿀 상품을 골라 주세요.");
                    String product = product(request.product());
                    if (product.equals(row.getProduct())) throw invalid("지금과 같은 상품이에요.");
                    // 원래 주문이 할인을 받았으면(12-28~29 누구나 할인 기간 주문 포함) 바꾼 상품도 할인가로 둔다.
                    WinterOrderDtos.ProductPrice price = price(product, row.getDiscount() > 0 || row.getPreregId() != null);
                    row.setProduct(product);
                    row.setListPrice(price.listPrice());
                    row.setDiscount(price.discount());
                    row.setAmount(price.amount());
                }
            }
            if (note != null) row.setAdminNote(note);
            row.setUpdatedAt(now);
            repository.saveAndFlush(row);
            log.info("winter-order.admin id={} action={} from={} to={} startsOn={} product={} by={}", row.getId(),
                    request.action(), from, row.getStatus(), row.getAccessStartsOn(), row.getProduct(), manager.getId());
            return row;
        });
        if (paid[0]) {
            boolean qa = users.findById(order.getUserId()).map(AppUser::isQaTestAccount).orElse(false);
            if (!qa) mailer.sendPaid(order);
            notifyPaid(order);
        }
        return adminView(order);
    }

    /**
     * 관리자가 보호자 계정에 이용권을 바로 연다. 결제 완료(PAID) 주문을 하나 만든다.
     *
     * <ul>
     *   <li>금액은 보호자가 주문할 때와 같다. 정가를 적고, 사전신청한 계정이면 그 상품의 사전신청 할인을 뺀 값이 amount다.</li>
     *   <li>입금 대기·확인 중 주문이 있으면 그 주문을 취소(CANCELED)하고 새 주문을 만든다. 이미 이용권이 열려 있으면 409다.</li>
     *   <li>1일 차는 startsOn이 있으면 그날, 없으면 입금 확인과 같은 규칙(오늘, 정규반 시작 전이면 시작일)이다.</li>
     *   <li>결제 완료 메일(MAIL-05)을 보낸다. QA 테스트 계정에는 보내지 않는다.</li>
     *   <li>주문 기간(opens-at ~ closes-at)과 상관없이 줄 수 있다.</li>
     * </ul>
     */
    public WinterOrderDtos.AdminItem adminGrant(UUID userId, WinterOrderDtos.AdminGrant request) {
        AppUser manager = access.requireManager();
        if (userId == null || request == null) throw invalid("이용권을 줄 계정과 상품을 골라 주세요.");
        if (request.product() == null || request.product().isBlank()) throw invalid("기본형이나 프리미엄 중에서 골라 주세요.");
        String product = product(request.product());
        String reason = text(request.note());
        if (reason == null) throw invalid("이용권을 주는 사유를 적어 주세요.");
        AppUser user = users.findById(userId).filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "계정을 찾을 수 없어요.", 404));
        if (user.getRole() != Role.PARENT) throw invalid("모험대 이용권은 보호자 계정에만 줄 수 있어요.");
        Instant now = clock.instant();
        // 사전신청 연결은 따로 쓰기 트랜잭션을 열 수 있어서 잠그기 전에 미리 읽는다.
        WinterOrderDtos.Quote quote = quote(user, now, product);
        UUID preregId = quote.preregApplied() ? preregId(user.getId()) : null;
        WinterOrder order = tx.execute(status -> {
            WinterOrder current = lockLatest(user.getId());
            UUID currentId = current == null ? null : current.getId();
            if (!java.util.Objects.equals(currentId, request.expectedOrderId())) {
                throw state("그새 이 계정의 주문이 바뀌었어요. 목록을 새로고침해 주세요.");
            }
            if (current != null && overdue(current, now)) expire(current, now);
            if (current != null && WinterOrderStatus.PASS_OPEN.contains(current.getStatus())) {
                throw state("이미 이용권이 열린 주문이 있어요. 상품이나 1일 차를 바꾸려면 그 주문에서 바꿔 주세요.");
            }
            if (current != null && WinterOrderStatus.AWAITING_DEPOSIT.contains(current.getStatus())) {
                current.setStatus(WinterOrderStatus.CANCELED);
                current.setCanceledAt(now);
                current.setAdminNote(text("관리자 부여로 취소" + (current.getAdminNote() == null ? ""
                        : " · " + current.getAdminNote())));
                current.setUpdatedAt(now);
                repository.saveAndFlush(current);
                log.info("winter-order.admin id={} action=CANCEL_FOR_GRANT from={} by={}", current.getId(),
                        WinterOrderStatus.PENDING, manager.getId());
            }
            WinterOrder row = newOrder(user, quote, product, preregId, null, new WinterOrderDtos.PlaceRequest(true), now);
            LocalDate first = request.startsOn() != null ? request.startsOn()
                    : WinterAdventure.firstDay(LocalDate.ofInstant(now, KST), settings.regularStartsOn());
            row.setAccessStartsOn(first);
            row.setAccessEndsOn(WinterAdventure.lastDay(first));
            row.setStatus(WinterOrderStatus.PAID);
            row.setDepositDeadlineAt(now);
            row.setPaidAt(now);
            row.setConfirmedBy(manager.getId());
            row.setEntryFrom("admin");
            row.setAdminNote(text("관리자 부여: " + reason));
            try {
                repository.saveAndFlush(row);
            } catch (DataIntegrityViolationException duplicate) {
                throw ApiException.contractError(ErrorCode.WINTER_ORDER_EXISTS,
                        "이 계정에 다른 주문이 있어요. 목록을 새로고침해 주세요.");
            }
            log.info("winter-order.admin id={} action=GRANT product={} amount={} startsOn={} user={} by={}", row.getId(),
                    product, row.getAmount(), first, user.getId(), manager.getId());
            return row;
        });
        if (!user.isQaTestAccount()) mailer.sendPaid(order);
        notifyPaid(order);
        return adminView(order);
    }

    /**
     * QA 공용 테스트 계정 '보호자(이용권)'에 기본형 이용권을 열어 둔다. 세션을 줄 때마다 부른다.
     *
     * <ul>
     *   <li>열린 이용권이 있고 아직 끝나지 않았으면 그대로 둔다.</li>
     *   <li>열린 이용권이 끝났으면 오늘을 1일 차로 다시 잡는다. QA 기간이 길어져도 계속 쓸 수 있다.</li>
     *   <li>없으면 결제 완료 주문을 새로 만든다. 입금 대기 주문은 취소한다. 메일은 보내지 않는다.</li>
     *   <li>QA 테스트 보호자 계정이 아니면 아무것도 하지 않는다.</li>
     * </ul>
     */
    public void ensureTestPass(AppUser user) {
        if (user == null || !user.isQaTestAccount() || user.getRole() != Role.PARENT) return;
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, KST);
        WinterOrderDtos.Quote quote = quote(user, now, PRODUCT);
        tx.executeWithoutResult(status -> {
            WinterOrder current = lockLatest(user.getId());
            if (current != null && overdue(current, now)) expire(current, now);
            if (current != null && WinterOrderStatus.PASS_OPEN.contains(current.getStatus())) {
                if (current.getAccessEndsOn() != null && !current.getAccessEndsOn().isBefore(today)) return;
                LocalDate first = WinterAdventure.firstDay(today, settings.regularStartsOn());
                current.setAccessStartsOn(first);
                current.setAccessEndsOn(WinterAdventure.lastDay(first));
                current.setUpdatedAt(now);
                repository.saveAndFlush(current);
                log.info("winter-order.qa-test id={} action=RESTART startsOn={}", current.getId(), first);
                return;
            }
            if (current != null && WinterOrderStatus.AWAITING_DEPOSIT.contains(current.getStatus())) {
                current.setStatus(WinterOrderStatus.CANCELED);
                current.setCanceledAt(now);
                current.setUpdatedAt(now);
                repository.saveAndFlush(current);
            }
            WinterOrder row = newOrder(user, quote, PRODUCT, null, null, new WinterOrderDtos.PlaceRequest(true), now);
            LocalDate first = WinterAdventure.firstDay(today, settings.regularStartsOn());
            row.setAccessStartsOn(first);
            row.setAccessEndsOn(WinterAdventure.lastDay(first));
            row.setStatus(WinterOrderStatus.PAID);
            row.setDepositDeadlineAt(now);
            row.setPaidAt(now);
            row.setEntryFrom("qa-test");
            row.setAdminNote("QA 테스트 계정 이용권");
            repository.saveAndFlush(row);
            log.info("winter-order.qa-test id={} action=GRANT startsOn={} user={}", row.getId(), first, user.getId());
        });
    }

    /** 관리자 화면 금액 미리보기. 상품마다 정가와 사전신청했을 때의 할인·금액이다. */
    List<WinterOrderDtos.ProductPrice> adminPrices() {
        return List.of(price(PRODUCT, true), price(PREMIUM, true));
    }

    /**
     * 오늘 이용 중인 가정과 몇 일 차인지. 안내 메일과 주간 리포트를 사람이 챙길 때 본다.
     * 오늘 활동이 열린 가정이 위로 오고, 그다음은 1일 차가 빠른 순서다.
     */
    public WinterOrderDtos.TodayList adminToday() {
        access.requireManager();
        LocalDate today = LocalDate.ofInstant(clock.instant(), KST);
        List<WinterOrder> rows = tx.execute(s -> repository.findInUse(WinterPreregService.EVENT_CODE,
                WinterOrderStatus.PASS_OPEN, today));
        java.util.Set<UUID> qa = new java.util.HashSet<>();
        users.findAllById(rows.stream().map(WinterOrder::getUserId).toList()).forEach(user -> {
            if (user.isQaTestAccount()) qa.add(user.getId());
        });
        List<WinterOrderDtos.TodayItem> items = rows.stream()
                .map(o -> new WinterOrderDtos.TodayItem(o.getId(), o.getOrderNo(), o.getAccountEmail(),
                        o.getAccessStartsOn(), o.getAccessEndsOn(),
                        (int) WinterAdventure.dayNumber(o.getAccessStartsOn(), today), adventure.openedToday(o),
                        qa.contains(o.getUserId())))
                .sorted(java.util.Comparator.comparing((WinterOrderDtos.TodayItem i) -> i.openedToday().isEmpty())
                        .thenComparing(WinterOrderDtos.TodayItem::startsOn))
                .toList();
        return new WinterOrderDtos.TodayList(today, items);
    }

    /** 입금 기한이 지난 입금 대기 주문을 EXPIRED로 바꾼다. */
    @Scheduled(fixedDelayString = "${qstory.winter-order.expire-every:PT5M}", initialDelayString = "PT1M")
    public void expireOverdue() {
        Instant now = clock.instant();
        try {
            Integer count = tx.execute(status -> {
                List<WinterOrder> rows = repository.findByStatusAndDepositDeadlineAtBefore(WinterOrderStatus.PENDING, now);
                rows.forEach(row -> expire(row, now));
                return rows.size();
            });
            if (count != null && count > 0) log.info("winter-order.expired count={}", count);
        } catch (RuntimeException error) {
            log.warn("winter-order.expire-failed reason={}", error.getClass().getSimpleName());
        }
    }

    // ---------------------------------------------------------------- 안쪽

    WinterOrderDtos.Quote quote(AppUser user, Instant now) {
        return quote(user, now, PRODUCT);
    }

    /**
     * product의 금액을 맨 위 칸에 싣고, 고를 수 있는 상품 전부를 products에 싣는다.
     * 예전 화면은 맨 위 칸(기본형)만 읽는다.
     */
    private WinterOrderDtos.Quote quote(AppUser user, Instant now, String product) {
        boolean applied = preregApplied(user.getId());
        // 사전 신청(1월 3일까지) 내역이 있는 계정만 할인가다. 없으면 1월 11일까지 정가로 산다(12-29 피그마 PAY-01C 기준).
        boolean discounted = applied;
        WinterCohort cohort = now.isBefore(settings.encoreFrom()) ? WinterCohort.REGULAR : WinterCohort.ENCORE;
        List<WinterOrderDtos.ProductPrice> products = List.of(price(PRODUCT, discounted), price(PREMIUM, discounted));
        WinterOrderDtos.ProductPrice chosen = price(product, discounted);
        return new WinterOrderDtos.Quote(open(user, now), kst(settings.opensAt()), kst(settings.closesAt()), product,
                chosen.listPrice(), chosen.discount(), chosen.amount(), applied,
                WinterPreregService.accountEmail(user), cohort, previewStart(now), WinterAdventure.lastDay(previewStart(now)),
                settings.depositHours(), products);
    }

    private WinterOrderDtos.ProductPrice price(String product, boolean discounted) {
        int list = settings.listPrice(product);
        int discount = discounted ? Math.min(settings.preregDiscount(product), list) : 0;
        return new WinterOrderDtos.ProductPrice(product, list, discount, list - discount);
    }

    /** 주문 본문의 상품. 비면 기본형, 모르는 값은 400이다. */
    /**
     * 프리미엄은 실물 그림책을 만들 아이 한 명을 꼭 고른다. 그 계정의 아이여야 한다.
     * 기본형은 책이 없으니 보내온 값이 있어도 쓰지 않는다. 관리자 부여·상품 바꾸기는 아이 없이 둔다.
     */
    private Child bookChild(AppUser user, String product, UUID childId) {
        if (!PREMIUM.equals(product)) return null;
        if (childId == null) throw invalid("프리미엄은 그림책을 만들 아이를 한 명 골라 주세요.");
        return children.findByIdAndParent_Id(childId, user.getId())
                .orElseThrow(() -> invalid("이 계정에 등록된 아이가 아니에요. 아이를 다시 골라 주세요."));
    }

    /**
     * 프리미엄 배송지를 확인하고 다듬는다. 동의가 없거나 칸이 비었거나 형식이 틀리면 400이다.
     * 연락처는 '-'와 공백을 빼고 숫자 9~11자리, 우편번호는 숫자 5자리다. 상세 주소는 없어도 된다.
     */
    static Shipping shipping(WinterOrderDtos.ShippingRequest request) {
        if (request == null) throw invalid("프리미엄은 그림책을 받을 배송지를 적어 주세요.");
        if (!Boolean.TRUE.equals(request.agreed())) throw invalid("배송지 개인정보 수집·이용에 동의해 주세요.");
        String name = strip(request.name());
        if (name == null) throw invalid("받는 분 이름을 적어 주세요.");
        if (name.length() > MAX_SHIP_NAME) throw invalid("받는 분 이름은 40자까지 쓸 수 있어요.");
        String rawPhone = strip(request.phone());
        if (rawPhone == null) throw invalid("받는 분 연락처를 적어 주세요.");
        String phone = rawPhone.replaceAll("[\\s-]", "");
        if (!phone.matches("[0-9]{9,11}")) throw invalid("연락처는 숫자 9~11자리로 적어 주세요.");
        String zip = strip(request.zip());
        if (zip == null) throw invalid("우편번호를 적어 주세요.");
        if (!zip.matches("[0-9]{5}")) throw invalid("우편번호는 숫자 5자리예요.");
        String address = strip(request.address());
        if (address == null) throw invalid("주소를 적어 주세요.");
        if (address.length() > MAX_SHIP_ADDRESS) throw invalid("주소는 200자까지 쓸 수 있어요.");
        String detail = strip(request.addressDetail());
        if (detail != null && detail.length() > MAX_SHIP_ADDRESS_DETAIL) {
            throw invalid("상세 주소는 100자까지 쓸 수 있어요.");
        }
        return new Shipping(name, phone, zip, address, detail);
    }

    private static void applyShipping(WinterOrder row, Shipping shipping, Instant now) {
        row.setShipName(shipping.name());
        row.setShipPhone(shipping.phone());
        row.setShipZip(shipping.zip());
        row.setShipAddress(shipping.address());
        row.setShipAddressDetail(shipping.addressDetail());
        row.setShipAgreedAt(now);
    }

    /** 환불 사유. 비면 null, 모르는 값은 400이다. 대소문자는 가리지 않는다. */
    static String refundReason(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String value = raw.strip().toUpperCase(Locale.ROOT);
        if (REFUND_REASONS.contains(value)) return value;
        throw invalid("환불 사유를 목록에서 골라 주세요.");
    }

    /** 앞뒤 공백만 지운다. 비면 null. 길이는 자르지 않는다(넘으면 부르는 쪽에서 400). */
    private static String strip(String raw) {
        if (raw == null) return null;
        String value = raw.strip();
        return value.isEmpty() ? null : value;
    }

    static String product(String raw) {
        if (raw == null || raw.isBlank()) return PRODUCT;
        String value = raw.strip().toUpperCase(Locale.ROOT);
        if (PRODUCT.equals(value) || PREMIUM.equals(value)) return value;
        throw invalid("기본형이나 프리미엄 중에서 골라 주세요.");
    }

    private boolean open(AppUser user, Instant now) {
        if (user.isQaTestAccount()) return true;
        return !now.isBefore(settings.opensAt()) && now.isBefore(settings.closesAt());
    }

    private ApiException closed(Instant now) {
        if (now.isBefore(settings.opensAt())) {
            ZonedDateTime at = settings.opensAt().atZone(KST);
            return ApiException.contractError(ErrorCode.WINTER_ORDER_CLOSED,
                    "그림책 모험대는 " + at.getMonthValue() + "월 " + at.getDayOfMonth() + "일부터 구매할 수 있어요.");
        }
        return ApiException.contractError(ErrorCode.WINTER_ORDER_CLOSED, "그림책 모험대 1기 구매가 마감됐어요.");
    }

    private boolean preregApplied(UUID userId) {
        return prereg.mine(userId).applied();
    }

    private UUID preregId(UUID userId) {
        WinterPreregDtos.Mine mine = prereg.mine(userId);
        return mine.applied() && mine.application() != null ? mine.application().id() : null;
    }

    private WinterOrder newOrder(AppUser user, WinterOrderDtos.Quote quote, String product, UUID preregId,
                                 Child bookChild, WinterOrderDtos.PlaceRequest request, Instant now) {
        WinterOrder row = new WinterOrder();
        row.setId(UUID.randomUUID());
        row.setOrderNo(String.format(Locale.ROOT, "W%04d", repository.nextOrderNo()));
        row.setEventCode(WinterPreregService.EVENT_CODE);
        row.setUserId(user.getId());
        row.setAccountEmail(quote.accountEmail());
        row.setProduct(product);
        row.setListPrice(quote.listPrice());
        row.setDiscount(quote.discount());
        row.setAmount(quote.amount());
        row.setPreregId(preregId);
        if (bookChild != null) {
            row.setBookChildId(bookChild.getId());
            row.setBookChildName(bookChild.getName());
        }
        row.setCohort(quote.cohort());
        row.setAccessStartsOn(quote.accessStartsOn());
        row.setAccessEndsOn(quote.accessEndsOn());
        row.setStatus(WinterOrderStatus.PENDING);
        row.setTermsAgreedAt(now);
        row.setDepositDeadlineAt(now.plus(Duration.ofHours(settings.depositHours())));
        row.setEntryFrom(WinterPreregService.tag(request.entryFrom()));
        row.setUtmSource(WinterPreregService.tag(request.utmSource()));
        row.setUtmMedium(WinterPreregService.tag(request.utmMedium()));
        row.setUtmCampaign(WinterPreregService.tag(request.utmCampaign()));
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        return row;
    }

    /**
     * 관리자가 모험책 단계, 원고, 날짜를 적는다(202). 프리미엄 주문만 된다. null인 칸은 그대로 둔다.
     * 원고를 새로 올리면 지난 확정 시각은 지운다.
     */
    public WinterOrderDtos.AdminItem adminUpdateBook(UUID id, WinterOrderDtos.AdminBookUpdate request) {
        access.requireManager();
        if (request == null) throw invalid("바꿀 내용을 보내 주세요.");
        List<java.util.Map<String, String>> pages = request.proofPages() == null ? null : proofPages(request.proofPages());
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = repository.lockById(id)
                    .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "주문을 찾을 수 없어요.", 404));
            if (!PREMIUM.equals(row.getProduct())) throw state("기본형 주문에는 모험책이 없어요.");
            if (request.stage() != null) row.setBookStage(request.stage().name());
            if (pages != null) {
                row.setBookProofPages(pages.isEmpty() ? null : pages);
                row.setBookProofConfirmedAt(null);
            }
            if (request.proofDueOn() != null) row.setBookProofDueOn(request.proofDueOn());
            if (request.shipExpectedOn() != null) row.setBookShipExpectedOn(request.shipExpectedOn());
            row.setUpdatedAt(now);
            repository.save(row);
            log.info("winter-order.book-updated id={} stage={}", row.getId(), row.getBookStage());
            return row;
        });
        return adminView(order);
    }

    private static List<java.util.Map<String, String>> proofPages(List<WinterOrderDtos.ProofPage> raw) {
        if (raw.size() > MAX_PROOF_PAGES) throw invalid("원고는 40쪽까지 올릴 수 있어요.");
        List<java.util.Map<String, String>> pages = new java.util.ArrayList<>();
        for (WinterOrderDtos.ProofPage page : raw) {
            String label = page == null || page.label() == null ? "" : page.label().strip();
            String url = page == null || page.url() == null ? "" : page.url().strip();
            if (label.isEmpty() || label.length() > MAX_PROOF_LABEL) throw invalid("원고 쪽 이름은 1~60자로 적어 주세요.");
            if (!url.startsWith("https://") || url.length() > MAX_PROOF_URL) {
                throw invalid("원고 그림 주소는 https로 시작해야 해요.");
            }
            pages.add(java.util.Map.of("label", label, "url", url));
        }
        return pages;
    }

    private Optional<WinterOrder> latest(UUID userId) {
        return repository.findFirstByEventCodeAndUserIdOrderByCreatedAtDesc(WinterPreregService.EVENT_CODE, userId);
    }

    private WinterOrder lockLatest(UUID userId) {
        return latest(userId).flatMap(row -> repository.lockById(row.getId())).orElse(null);
    }

    private static boolean overdue(WinterOrder order, Instant now) {
        return order.getStatus() == WinterOrderStatus.PENDING && !now.isBefore(order.getDepositDeadlineAt());
    }

    private void expire(WinterOrder order, Instant now) {
        order.setStatus(WinterOrderStatus.EXPIRED);
        order.setExpiredAt(now);
        order.setUpdatedAt(now);
        repository.saveAndFlush(order);
        log.info("winter-order.expired id={}", order.getId());
    }

    private WinterOrderDtos.Mine mine(WinterOrder order, Instant now) {
        if (order == null) return new WinterOrderDtos.Mine(null, null, false, null);
        boolean showBank = WinterOrderStatus.AWAITING_DEPOSIT.contains(order.getStatus())
                || order.getStatus() == WinterOrderStatus.EXPIRED;
        boolean open = passOpen(order, LocalDate.ofInstant(now, KST));
        return new WinterOrderDtos.Mine(view(order), showBank ? bank() : null, open,
                hasSchedule(order) ? adventure.schedule(order) : null);
    }

    /**
     * 일정은 결제된 이용권이면 이용 기간이 끝나도 준다. 리포트 목록과 서재 모험록이 이 일정으로 주차를 그린다.
     * 새 활동을 열지는 passOpen이 정한다. 취소 · 만료 · 환불 완료 주문은 일정이 없다.
     */
    static boolean hasSchedule(WinterOrder order) {
        return WinterOrderStatus.PASS_OPEN.contains(order.getStatus()) && order.getAccessStartsOn() != null;
    }

    static boolean passOpen(WinterOrder order, LocalDate today) {
        return WinterOrderStatus.PASS_OPEN.contains(order.getStatus()) && !today.isAfter(order.getAccessEndsOn());
    }

    WinterOrderDtos.Bank bank() {
        if (!settings.bankReady()) return new WinterOrderDtos.Bank(false, null, null, null);
        return new WinterOrderDtos.Bank(true, settings.bankName(), settings.bankAccount(), settings.bankHolder());
    }

    private String bankLine() {
        return settings.bankName() + " " + settings.bankAccount() + " (" + settings.bankHolder() + ")";
    }

    /** 오늘 입금을 확인한다고 쳤을 때의 1일 차. 주문 화면과 주문서에 미리 보여 주는 값이다. */
    private LocalDate previewStart(Instant now) {
        return WinterAdventure.firstDay(LocalDate.ofInstant(now, KST), settings.regularStartsOn());
    }

    private AppUser requireParent(UUID userId) {
        AppUser user = users.findById(userId).filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.UNAUTHENTICATED, "로그인이 필요해요.", 401));
        if (user.getRole() != Role.PARENT) throw ApiException.contractError(ErrorCode.FORBIDDEN, PARENT_ONLY, 403);
        return user;
    }

    /** 보호자가 적은 글자. 앞뒤 공백을 지우고 100자로 자른다. 비면 null. */
    static String text(String raw) {
        if (raw == null) return null;
        String value = raw.strip();
        if (value.isEmpty()) return null;
        return value.length() > MAX_TEXT ? value.substring(0, MAX_TEXT) : value;
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }

    private static ApiException state(String message) {
        return ApiException.contractError(ErrorCode.WINTER_ORDER_STATE, message);
    }

    static OffsetDateTime kst(Instant at) {
        return at == null ? null : at.atZone(KST).toOffsetDateTime();
    }

    static WinterOrderDtos.Order view(WinterOrder o) {
        return new WinterOrderDtos.Order(o.getId(), o.getOrderNo(), o.getStatus(), o.getProduct(), o.getListPrice(),
                o.getDiscount(), o.getAmount(), o.getCohort(), o.getAccessStartsOn(), o.getAccessEndsOn(),
                o.getAccountEmail(), kst(o.getDepositDeadlineAt()), kst(o.getCreatedAt()), kst(o.getPaidAt()),
                kst(o.getRefundRequestedAt()), o.getBookChildId(), o.getBookChildName(), shippingView(o),
                o.getRefundReason(), bookView(o));
    }

    /** 프리미엄 주문의 모험책(202). 기본형이면 null이다. */
    static WinterOrderDtos.Book bookView(WinterOrder o) {
        if (!PREMIUM.equals(o.getProduct())) return null;
        List<WinterOrderDtos.ProofPage> pages = o.getBookProofPages() == null ? List.of()
                : o.getBookProofPages().stream()
                        .map(page -> new WinterOrderDtos.ProofPage(page.get("label"), page.get("url"))).toList();
        WinterOrderDtos.BookStage stage = o.getBookStage() == null ? null : WinterOrderDtos.BookStage.valueOf(o.getBookStage());
        return new WinterOrderDtos.Book(stage, pages, o.getBookProofDueOn(), o.getBookShipExpectedOn(),
                kst(o.getBookProofConfirmedAt()), o.getBookProofNote(), kst(o.getBookProofNotedAt()));
    }

    /** 배송지가 없으면 null이다. 기본형과 관리자 부여 주문, 배송지를 아직 안 적은 주문이 그렇다. */
    static WinterOrderDtos.ShippingInfo shippingView(WinterOrder o) {
        if (o.getShipName() == null && o.getShipAddress() == null) return null;
        return new WinterOrderDtos.ShippingInfo(o.getShipName(), o.getShipPhone(), o.getShipZip(), o.getShipAddress(),
                o.getShipAddressDetail());
    }

    static WinterOrderDtos.AdminItem adminView(WinterOrder o) {
        return new WinterOrderDtos.AdminItem(o.getId(), o.getOrderNo(), o.getStatus(), o.getAccountEmail(), o.getAmount(),
                o.getDiscount(), o.getCohort(), o.getAccessStartsOn(), o.getAccessEndsOn(), kst(o.getCreatedAt()),
                kst(o.getDepositDeadlineAt()), o.getDepositorName(), o.getDepositedAtText(), o.getDepositedAmountText(),
                kst(o.getPaidAt()), kst(o.getRefundRequestedAt()), o.getAdminNote(), o.getEntryFrom(), o.getUtmSource(),
                o.getUtmMedium(), o.getUtmCampaign(), o.getProduct(), o.getBookChildId(), o.getBookChildName(),
                shippingView(o), kst(o.getShipAgreedAt()), o.getRefundReason(), bookView(o));
    }
}
