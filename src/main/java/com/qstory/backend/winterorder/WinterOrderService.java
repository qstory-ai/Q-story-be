package com.qstory.backend.winterorder;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.service.QaAccessService;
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
 *   <li>반은 주문 시각으로 정한다. encore-from(기본 1월 7일 0시) 전이면 정규반, 그 뒤면 앵콜반이다. 반은 기록으로만 남는다.</li>
 *   <li>이용 기간은 가정마다 다르다(WinterAdventure). 입금을 확인한 날이 1일 차이고 28일 차까지 쓴다. regular-starts-on
 *       (기본 1월 4일) 전에 확인하면 그날이 1일 차다. 주문할 때 적어 두는 기간은 오늘 확인한다고 쳤을 때의 미리보기다.</li>
 *   <li>주문 기간은 opens-at ~ closes-at이다. QA 테스트 계정은 기간과 상관없이 주문할 수 있다(dev QA용).</li>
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
    private final WinterPreregService prereg;
    private final QaAccessService access;
    private final WinterOrderMailer mailer;
    private final WinterAdventureService adventure;
    private final TransactionTemplate tx;
    private final Settings settings;
    private final Clock clock;

    @Autowired
    public WinterOrderService(WinterOrderRepository repository, AppUserRepository users, WinterPreregService prereg,
            QaAccessService access, WinterOrderMailer mailer, WinterAdventureService adventure,
            PlatformTransactionManager txManager,
            @Value("${qstory.winter-order.opens-at:2027-01-04T00:00:00+09:00}") String opensAt,
            @Value("${qstory.winter-order.closes-at:2027-01-12T00:00:00+09:00}") String closesAt,
            @Value("${qstory.winter-order.encore-from:2027-01-07T00:00:00+09:00}") String encoreFrom,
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
        this(repository, users, prereg, access, mailer, adventure, txManager, new Settings(
                OffsetDateTime.parse(opensAt.trim()).toInstant(), OffsetDateTime.parse(closesAt.trim()).toInstant(),
                OffsetDateTime.parse(encoreFrom.trim()).toInstant(), LocalDate.parse(regularStartsOn.trim()),
                LocalDate.parse(regularEndsOn.trim()), LocalDate.parse(encoreStartsOn.trim()),
                LocalDate.parse(encoreEndsOn.trim()), listPrice, preregDiscount, depositHours,
                bankName.trim(), bankAccount.trim(), bankHolder.trim(), premiumListPrice, premiumPreregDiscount),
                Clock.systemUTC());
    }

    WinterOrderService(WinterOrderRepository repository, AppUserRepository users, WinterPreregService prereg,
            QaAccessService access, WinterOrderMailer mailer, WinterAdventureService adventure,
            PlatformTransactionManager txManager, Settings settings, Clock clock) {
        this.adventure = adventure;
        this.repository = repository;
        this.users = users;
        this.prereg = prereg;
        this.access = access;
        this.mailer = mailer;
        this.tx = new TransactionTemplate(txManager);
        this.settings = settings;
        this.clock = clock;
    }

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
                WinterOrder row = newOrder(user, quote, product, preregId, request, now);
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

    /** 환불 요청(RFD-01). 이용권은 환불이 끝날 때까지 열려 있다. */
    public WinterOrderDtos.Mine requestRefund(UUID userId) {
        AppUser user = requireParent(userId);
        Instant now = clock.instant();
        WinterOrder order = tx.execute(status -> {
            WinterOrder row = lockLatest(user.getId());
            if (row == null) throw state("환불을 요청할 주문이 없어요.");
            if (row.getStatus() == WinterOrderStatus.REFUND_REQUESTED) return row;
            if (row.getStatus() != WinterOrderStatus.PAID) throw state("환불을 요청할 주문이 없어요.");
            row.setStatus(WinterOrderStatus.REFUND_REQUESTED);
            row.setRefundRequestedAt(now);
            row.setUpdatedAt(now);
            repository.save(row);
            log.info("winter-order.refund-requested id={}", row.getId());
            return row;
        });
        return mine(order, now);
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
            }
            if (note != null) row.setAdminNote(note);
            row.setUpdatedAt(now);
            repository.saveAndFlush(row);
            log.info("winter-order.admin id={} action={} from={} to={} startsOn={} by={}", row.getId(), request.action(),
                    from, row.getStatus(), row.getAccessStartsOn(), manager.getId());
            return row;
        });
        if (paid[0]) {
            boolean qa = users.findById(order.getUserId()).map(AppUser::isQaTestAccount).orElse(false);
            if (!qa) mailer.sendPaid(order);
        }
        return adminView(order);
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
        WinterCohort cohort = now.isBefore(settings.encoreFrom()) ? WinterCohort.REGULAR : WinterCohort.ENCORE;
        List<WinterOrderDtos.ProductPrice> products = List.of(price(PRODUCT, applied), price(PREMIUM, applied));
        WinterOrderDtos.ProductPrice chosen = price(product, applied);
        return new WinterOrderDtos.Quote(open(user, now), kst(settings.opensAt()), kst(settings.closesAt()), product,
                chosen.listPrice(), chosen.discount(), chosen.amount(), applied,
                WinterPreregService.accountEmail(user), cohort, previewStart(now), WinterAdventure.lastDay(previewStart(now)),
                settings.depositHours(), products);
    }

    private WinterOrderDtos.ProductPrice price(String product, boolean applied) {
        int list = settings.listPrice(product);
        int discount = applied ? Math.min(settings.preregDiscount(product), list) : 0;
        return new WinterOrderDtos.ProductPrice(product, list, discount, list - discount);
    }

    /** 주문 본문의 상품. 비면 기본형, 모르는 값은 400이다. */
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
                                 WinterOrderDtos.PlaceRequest request, Instant now) {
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
                open ? adventure.schedule(order) : null);
    }

    private static boolean passOpen(WinterOrder order, LocalDate today) {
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
                kst(o.getRefundRequestedAt()));
    }

    static WinterOrderDtos.AdminItem adminView(WinterOrder o) {
        return new WinterOrderDtos.AdminItem(o.getId(), o.getOrderNo(), o.getStatus(), o.getAccountEmail(), o.getAmount(),
                o.getDiscount(), o.getCohort(), o.getAccessStartsOn(), o.getAccessEndsOn(), kst(o.getCreatedAt()),
                kst(o.getDepositDeadlineAt()), o.getDepositorName(), o.getDepositedAtText(), o.getDepositedAmountText(),
                kst(o.getPaidAt()), kst(o.getRefundRequestedAt()), o.getAdminNote(), o.getEntryFrom(), o.getUtmSource(),
                o.getUtmMedium(), o.getUtmCampaign(), o.getProduct());
    }
}
