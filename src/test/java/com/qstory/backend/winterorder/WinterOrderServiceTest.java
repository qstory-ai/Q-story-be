package com.qstory.backend.winterorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.winterprereg.WinterPreregDtos;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

/** 189: 주문 기간, 사전신청 할인, 반 배정, 입금 기한, 중복 주문, 입금 정보, 환불 요청, 관리자 입금 확인. */
class WinterOrderServiceTest {

    /** 1월 5일 낮 12시(KST). 정규반 기간이다. */
    private static final Instant REGULAR_TIME = Instant.parse("2027-01-05T03:00:00Z");
    /** 1월 7일 0시(KST). 여기부터 앵콜반이다. */
    private static final Instant ENCORE_TIME = Instant.parse("2027-01-06T15:00:00Z");

    private final WinterOrderRepository repo = mock(WinterOrderRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final ChildRepository children = mock(ChildRepository.class);
    private final UUID childId = UUID.randomUUID();
    private final WinterPreregService prereg = mock(WinterPreregService.class);
    private final QaAccessService access = mock(QaAccessService.class);
    private final WinterOrderMailer mailer = mock(WinterOrderMailer.class);
    private final NotificationPublisher notifications = mock(NotificationPublisher.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    /** 저장소 대신 쓰는 메모리 표. 살아 있는 주문은 계정마다 하나라는 부분 유일 인덱스도 흉내 낸다. */
    private final List<WinterOrder> table = new ArrayList<>();
    private final AtomicLong seq = new AtomicLong(101);
    private final UUID userId = UUID.randomUUID();
    private final UUID managerId = UUID.randomUUID();
    private AppUser parent;

    private static WinterOrderService.Settings settings(String bankName) {
        return new WinterOrderService.Settings(Instant.parse("2026-12-27T15:00:00Z"),
                Instant.parse("2027-01-17T15:00:00Z"), ENCORE_TIME, LocalDate.of(2027, 1, 4), LocalDate.of(2027, 2, 3),
                LocalDate.of(2027, 1, 11), LocalDate.of(2027, 2, 10), 24900, 5000, 24, bankName, "000-0000-0000",
                "(주)큐스토리", 59900, 10000);
    }

    private WinterAdventureService adventureAt(Instant now) {
        return new WinterAdventureService(repo, List.of("SN"), Clock.fixed(now, ZoneOffset.UTC));
    }

    private WinterOrderService at(Instant now) {
        return new WinterOrderService(repo, users, children, prereg, access, mailer, adventureAt(now), notifications, txManager, settings("큐스토리은행"),
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private WinterOrderService noBankAt(Instant now) {
        return new WinterOrderService(repo, users, children, prereg, access, mailer, adventureAt(now), notifications, txManager, settings(""),
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private static boolean active(WinterOrder row) {
        return WinterOrderStatus.ACTIVE.contains(row.getStatus());
    }

    @BeforeEach
    void setUp() {
        parent = AppUser.builder().id(userId).role(Role.PARENT).loginId("parent01").email("Parent@Example.com").build();
        Child child = mock(Child.class);
        when(child.getId()).thenReturn(childId);
        when(child.getName()).thenReturn("하늘");
        when(children.findByIdAndParent_Id(childId, userId)).thenReturn(Optional.of(child));
        when(users.findById(userId)).thenReturn(Optional.of(parent));
        AppUser manager = AppUser.builder().id(managerId).role(Role.TUTOR).loginId("manager").build();
        when(access.requireManager()).thenReturn(manager);
        when(prereg.mine(any())).thenReturn(new WinterPreregDtos.Mine(false, null));
        when(repo.nextOrderNo()).thenAnswer(i -> seq.getAndIncrement());
        when(repo.findFirstByEventCodeAndUserIdOrderByCreatedAtDesc(anyString(), any())).thenAnswer(i -> table.stream()
                .filter(r -> r.getEventCode().equals(i.getArgument(0)) && r.getUserId().equals(i.getArgument(1)))
                .max(Comparator.comparing(WinterOrder::getCreatedAt)));
        when(repo.findFirstByEventCodeAndUserIdAndStatusIn(anyString(), any(), any())).thenAnswer(i -> {
            Collection<?> statuses = i.getArgument(2);
            return table.stream().filter(r -> r.getEventCode().equals(i.getArgument(0))
                    && r.getUserId().equals(i.getArgument(1)) && statuses.contains(r.getStatus())).findFirst();
        });
        when(repo.lockById(any())).thenAnswer(i -> table.stream().filter(r -> r.getId().equals(i.getArgument(0))).findFirst());
        when(repo.findByStatusAndDepositDeadlineAtBefore(any(), any())).thenAnswer(i -> table.stream()
                .filter(r -> r.getStatus() == i.getArgument(0)
                        && r.getDepositDeadlineAt().isBefore(i.getArgument(1)))
                .toList());
        when(repo.saveAndFlush(any())).thenAnswer(i -> {
            WinterOrder row = i.getArgument(0);
            if (!table.contains(row)) {
                if (active(row) && table.stream().anyMatch(r -> active(r) && r.getUserId().equals(row.getUserId()))) {
                    throw new DataIntegrityViolationException("winter_order_active_user_uidx");
                }
                table.add(row);
            }
            return row;
        });
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private void preregistered() {
        WinterPreregDtos.Application app = new WinterPreregDtos.Application(UUID.randomUUID(),
                WinterPreregService.EVENT_CODE, "parent@example.com", "BASIC", true, null, true);
        when(prereg.mine(userId)).thenReturn(new WinterPreregDtos.Mine(true, app));
    }

    private static WinterOrderDtos.PlaceRequest agreed() {
        return new WinterOrderDtos.PlaceRequest(true);
    }

    private static WinterOrderDtos.ShippingRequest ship() {
        return new WinterOrderDtos.ShippingRequest(" 김하늘 ", "010-1234 5678", "04524", "서울 중구 세종대로 110", " 3층 ", true);
    }

    private WinterOrderDtos.PlaceRequest premium(WinterOrderDtos.ShippingRequest shipping) {
        return new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "PREMIUM", childId, shipping);
    }

    private static String reject(Runnable call) {
        ApiException error = assertThrows(ApiException.class, call::run);
        assertEquals(ErrorCode.VALIDATION_FAILED, error.code());
        return error.getMessage();
    }

    // ---------------------------------------------------------------- 프리미엄 배송지(195)

    @Test
    void placePremiumKeepsCleanedShipping() {
        WinterOrderDtos.PlaceResult result = at(REGULAR_TIME).place(userId, premium(ship()));
        WinterOrderDtos.ShippingInfo shipping = result.order().shipping();
        assertEquals("김하늘", shipping.name());
        assertEquals("01012345678", shipping.phone());
        assertEquals("04524", shipping.zip());
        assertEquals("서울 중구 세종대로 110", shipping.address());
        assertEquals("3층", shipping.addressDetail());
        assertNull(result.order().refundReason());
        WinterOrder row = table.get(0);
        assertEquals(REGULAR_TIME, row.getShipAgreedAt());
        WinterOrderDtos.AdminItem item = WinterOrderService.adminView(row);
        assertEquals("01012345678", item.shipping().phone());
        assertNotNull(item.shippingAgreedAt());
    }

    @Test
    void placePremiumWithoutDetailAddressIsFine() {
        WinterOrderDtos.PlaceResult result = at(REGULAR_TIME).place(userId,
                premium(new WinterOrderDtos.ShippingRequest("김하늘", "0212345678", "04524", "서울 중구", "  ", true)));
        assertNull(result.order().shipping().addressDetail());
        assertEquals("0212345678", result.order().shipping().phone());
    }

    @Test
    void placePremiumRequiresShippingAndConsent() {
        WinterOrderService service = at(REGULAR_TIME);
        assertTrue(reject(() -> service.place(userId, premium(null))).contains("배송지"));
        assertTrue(reject(() -> service.place(userId, premium(new WinterOrderDtos.ShippingRequest("김하늘",
                "01012345678", "04524", "서울", null, null)))).contains("동의"));
        assertTrue(reject(() -> service.place(userId, premium(new WinterOrderDtos.ShippingRequest("김하늘",
                "01012345678", "04524", "서울", null, false)))).contains("동의"));
        assertEquals("받는 분 이름을 적어 주세요.", reject(() -> service.place(userId, premium(
                new WinterOrderDtos.ShippingRequest("  ", "01012345678", "04524", "서울", null, true)))));
        assertEquals("주소를 적어 주세요.", reject(() -> service.place(userId, premium(
                new WinterOrderDtos.ShippingRequest("김하늘", "01012345678", "04524", " ", null, true)))));
        assertTrue(table.isEmpty());
    }

    @Test
    void placePremiumRejectsBadPhoneZipAndLongText() {
        WinterOrderService service = at(REGULAR_TIME);
        for (String phone : List.of("010-12a4-5678", "01234567", "010123456789", "+821012345678")) {
            assertEquals("연락처는 숫자 9~11자리로 적어 주세요.", reject(() -> service.place(userId, premium(
                    new WinterOrderDtos.ShippingRequest("김하늘", phone, "04524", "서울", null, true)))), phone);
        }
        for (String zip : List.of("1234", "123456", "04 524", "abcde")) {
            assertEquals("우편번호는 숫자 5자리예요.", reject(() -> service.place(userId, premium(
                    new WinterOrderDtos.ShippingRequest("김하늘", "01012345678", zip, "서울", null, true)))), zip);
        }
        assertTrue(reject(() -> service.place(userId, premium(new WinterOrderDtos.ShippingRequest("가".repeat(41),
                "01012345678", "04524", "서울", null, true)))).contains("40자"));
        assertTrue(reject(() -> service.place(userId, premium(new WinterOrderDtos.ShippingRequest("김하늘",
                "01012345678", "04524", "가".repeat(201), null, true)))).contains("200자"));
        assertTrue(reject(() -> service.place(userId, premium(new WinterOrderDtos.ShippingRequest("김하늘",
                "01012345678", "04524", "서울", "가".repeat(101), true)))).contains("100자"));
        assertTrue(table.isEmpty());
    }

    @Test
    void placeBasicIgnoresShipping() {
        WinterOrderDtos.PlaceResult result = at(REGULAR_TIME).place(userId,
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "BASIC", null,
                        new WinterOrderDtos.ShippingRequest("김하늘", "bad", "1", "서울", null, false)));
        assertEquals("BASIC", result.order().product());
        assertNull(result.order().shipping());
        assertNull(table.get(0).getShipName());
        assertNull(table.get(0).getShipAgreedAt());
    }

    @Test
    void parentCanFixShippingUntilPaid() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, premium(ship())).order().id();
        WinterOrderDtos.ShippingRequest moved =
                new WinterOrderDtos.ShippingRequest("김바다", "01099998888", "06236", "서울 강남구 테헤란로 1", null, true);
        assertEquals("김바다", service.updateShipping(userId, moved).order().shipping().name());

        service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null, null));
        Instant later = REGULAR_TIME.plusSeconds(3600);
        WinterOrderDtos.Mine paid = at(later).updateShipping(userId, ship());
        assertEquals(WinterOrderStatus.PAID, paid.order().status());
        assertEquals("01012345678", paid.order().shipping().phone());
        assertEquals(later, table.get(0).getShipAgreedAt());
    }

    @Test
    void shippingCanBeAddedLaterWhenAdminSwitchedToPremium() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null, null));
        service.adminAct(id, new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CHANGE_PRODUCT,
                WinterOrderStatus.PAID, null, null, "PREMIUM"));
        assertNull(service.mine(userId).order().shipping());
        assertEquals("김하늘", service.updateShipping(userId, ship()).order().shipping().name());
    }

    @Test
    void shippingUpdateIsBlockedForBasicRefundAndNoOrder() {
        WinterOrderService service = at(REGULAR_TIME);
        ApiException none = assertThrows(ApiException.class, () -> service.updateShipping(userId, ship()));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, none.code());

        service.place(userId, agreed());
        ApiException basic = assertThrows(ApiException.class, () -> service.updateShipping(userId, ship()));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, basic.code());
        service.cancel(userId);

        WinterOrderService next = at(REGULAR_TIME.plusSeconds(60));
        UUID id = next.place(userId, premium(ship())).order().id();
        next.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null, null));
        next.requestRefund(userId);
        ApiException refunding = assertThrows(ApiException.class, () -> next.updateShipping(userId, ship()));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, refunding.code());
    }

    @Test
    void shippingUpdateIsBlockedOnCanceledAndOverdueOrders() {
        WinterOrderService service = at(REGULAR_TIME);
        service.place(userId, premium(ship()));
        Instant overdue = REGULAR_TIME.plusSeconds(25 * 3600);
        assertEquals(ErrorCode.WINTER_ORDER_STATE,
                assertThrows(ApiException.class, () -> at(overdue).updateShipping(userId, ship())).code());
        service.cancel(userId);
        assertEquals(ErrorCode.WINTER_ORDER_STATE,
                assertThrows(ApiException.class, () -> service.updateShipping(userId, ship())).code());
    }

    @Test
    void shippingUpdateValidatesLikeOrdering() {
        WinterOrderService service = at(REGULAR_TIME);
        service.place(userId, premium(ship()));
        assertTrue(reject(() -> service.updateShipping(userId, null)).contains("배송지"));
        assertTrue(reject(() -> service.updateShipping(userId, new WinterOrderDtos.ShippingRequest("김하늘",
                "01012345678", "04524", "서울", null, false))).contains("동의"));
        assertEquals("01012345678", table.get(0).getShipPhone());
    }

    // ---------------------------------------------------------------- 환불 사유(195)

    private WinterOrderService paidService() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null, null));
        return service;
    }

    @Test
    void refundKeepsTheChosenReason() {
        WinterOrderDtos.Mine mine = paidService().requestRefund(userId, new WinterOrderDtos.RefundRequest(" hard_to_use "));
        assertEquals(WinterOrderStatus.REFUND_REQUESTED, mine.order().status());
        assertEquals("HARD_TO_USE", mine.order().refundReason());
        assertEquals("HARD_TO_USE", WinterOrderService.adminView(table.get(0)).refundReason());
    }

    @Test
    void refundWithoutBodyStillWorks() {
        WinterOrderService service = paidService();
        WinterOrderDtos.Mine mine = service.requestRefund(userId, null);
        assertEquals(WinterOrderStatus.REFUND_REQUESTED, mine.order().status());
        assertNull(mine.order().refundReason());
        // 사유 없이 요청한 뒤 다시 사유를 보내면 채운다. 이미 있으면 바꾸지 않는다.
        assertEquals("SCHEDULE", service.requestRefund(userId, new WinterOrderDtos.RefundRequest("SCHEDULE"))
                .order().refundReason());
        assertEquals("SCHEDULE", service.requestRefund(userId, new WinterOrderDtos.RefundRequest("OTHER"))
                .order().refundReason());
    }

    @Test
    void refundRejectsUnknownReasonBeforeTouchingTheOrder() {
        WinterOrderService service = paidService();
        assertEquals("환불 사유를 목록에서 골라 주세요.",
                reject(() -> service.requestRefund(userId, new WinterOrderDtos.RefundRequest("TOO_EXPENSIVE"))));
        assertEquals(WinterOrderStatus.PAID, table.get(0).getStatus());
        assertNull(WinterOrderService.refundReason("  "));
    }

    @Test
    void placeKeepsFlyerUtmOnTheOrder() {
        at(REGULAR_TIME).place(userId, new WinterOrderDtos.PlaceRequest(true, null, " Flyer ", "offline",
                "winter_beta<script>"));
        WinterOrder row = table.get(0);
        assertNull(row.getEntryFrom());
        assertEquals("flyer", row.getUtmSource());
        assertEquals("offline", row.getUtmMedium());
        assertEquals("winter_betascript", row.getUtmCampaign());
        WinterOrderDtos.AdminItem item = WinterOrderService.adminView(row);
        assertEquals("flyer", item.utmSource());
    }

    @Test
    void quoteListsBothProductsWithTheirPreregDiscount() {
        preregistered();
        WinterOrderDtos.Quote quote = at(REGULAR_TIME).quote(userId);
        assertEquals("BASIC", quote.product());
        assertEquals(19900, quote.amount());
        assertEquals(2, quote.products().size());
        WinterOrderDtos.ProductPrice premium = quote.products().get(1);
        assertEquals("PREMIUM", premium.product());
        assertEquals(59900, premium.listPrice());
        assertEquals(10000, premium.discount());
        assertEquals(49900, premium.amount());
    }

    @Test
    void placePremiumChargesPremiumPrice() {
        preregistered();
        WinterOrderDtos.PlaceResult result = at(REGULAR_TIME).place(userId,
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "premium", childId, ship()));
        assertEquals("PREMIUM", result.order().product());
        assertEquals(childId, result.order().bookChildId());
        assertEquals("하늘", result.order().bookChildName());
        assertEquals("하늘", WinterOrderService.adminView(table.get(0)).bookChildName());
        assertEquals(59900, result.order().listPrice());
        assertEquals(10000, result.order().discount());
        assertEquals(49900, result.order().amount());
        assertEquals("PREMIUM", WinterOrderService.adminView(table.get(0)).product());
    }

    @Test
    void placePremiumWithoutPreregPaysTheListPrice() {
        // 사전 신청 내역이 없으면 정가다(12-29 피그마 PAY-01C 기준).
        WinterOrderDtos.PlaceResult result = at(REGULAR_TIME).place(userId,
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "PREMIUM", childId, ship()));
        assertEquals(59900, result.order().amount());
        assertEquals(0, result.order().discount());
        assertNull(table.get(0).getPreregId());
    }

    @Test
    void placePremiumRequiresBookChild() {
        ApiException error = assertThrows(ApiException.class, () -> at(REGULAR_TIME).place(userId,
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "PREMIUM")));
        assertTrue(error.getMessage().contains("아이"));
        assertTrue(table.isEmpty());
    }

    @Test
    void placePremiumRejectsChildOfAnotherAccount() {
        UUID other = UUID.randomUUID();
        assertThrows(ApiException.class, () -> at(REGULAR_TIME).place(userId,
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "PREMIUM", other)));
        assertTrue(table.isEmpty());
    }

    @Test
    void placeBasicIgnoresChild() {
        WinterOrderDtos.PlaceResult result = at(REGULAR_TIME).place(userId,
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "BASIC", childId));
        assertEquals("BASIC", result.order().product());
        assertNull(result.order().bookChildId());
        verify(children, never()).findByIdAndParent_Id(any(), any());
    }

    @Test
    void placeRejectsUnknownProduct() {
        assertThrows(ApiException.class, () -> at(REGULAR_TIME).place(userId,
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "DELUXE")));
        assertTrue(table.isEmpty());
    }

    @Test
    void placeWithoutEntryLeavesUtmEmpty() {
        at(REGULAR_TIME).place(userId, agreed());
        assertNull(table.get(0).getUtmSource());
        assertNull(table.get(0).getEntryFrom());
    }

    @Test
    void quoteWithoutPreregShowsTheListPriceAndRegularCohort() {
        WinterOrderDtos.Quote quote = at(REGULAR_TIME).quote(userId);
        assertTrue(quote.open());
        assertEquals(24900, quote.listPrice());
        assertEquals(0, quote.discount());
        assertEquals(24900, quote.amount());
        assertFalse(quote.preregApplied());
        assertEquals("parent@example.com", quote.accountEmail());
        assertEquals(WinterCohort.REGULAR, quote.cohort());
        // 오늘 입금을 확인한다고 쳤을 때의 미리보기다. 1월 5일부터 한 달인 2월 4일까지.
        assertEquals(LocalDate.of(2027, 1, 5), quote.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 4), quote.accessEndsOn());
        assertEquals(24, quote.depositHours());
        assertEquals("2026-12-28T00:00+09:00", quote.opensAt().toString());
    }

    @Test
    void preregisteredAccountGetsTheDiscount() {
        preregistered();
        WinterOrderDtos.Quote quote = at(REGULAR_TIME).quote(userId);
        assertTrue(quote.preregApplied());
        assertEquals(5000, quote.discount());
        assertEquals(19900, quote.amount());
    }

    @Test
    void ordersFromJanuarySeventhKstGoToEncore() {
        WinterOrderDtos.Quote last = at(ENCORE_TIME.minusSeconds(1)).quote(userId);
        assertEquals(WinterCohort.REGULAR, last.cohort());
        WinterOrderDtos.Quote encore = at(ENCORE_TIME).quote(userId);
        assertEquals(WinterCohort.ENCORE, encore.cohort());
        assertEquals(LocalDate.of(2027, 1, 7), encore.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 6), encore.accessEndsOn());
    }

    @Test
    void beforeTheProgramStartsTheFirstDayIsJanuaryFourth() {
        // 12월 28일부터 일반 보호자도 살 수 있다. 1월 4일 전에 사면 이용은 1월 4일부터다.
        WinterOrderDtos.Quote quote = at(Instant.parse("2026-12-28T03:00:00Z")).quote(userId);
        assertTrue(quote.open());
        assertEquals(LocalDate.of(2027, 1, 4), quote.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 3), quote.accessEndsOn());
    }

    private UUID paidOn(Instant when) {
        WinterOrderService service = at(when);
        UUID id = service.place(userId, agreed()).order().id();
        service.adminAct(id, new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM,
                WinterOrderStatus.PENDING, null, null));
        return id;
    }

    @Test
    void lateBuyerGetsAFullMonthFromTheDayThePaymentIsConfirmed() {
        // 1월 12일 밤에 주문하고 1월 13일에 입금 확인. 1월 13일이 1일 차다.
        WinterOrderService service = at(Instant.parse("2027-01-12T13:00:00Z"));
        UUID id = service.place(userId, agreed()).order().id();
        at(Instant.parse("2027-01-13T01:00:00Z")).adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null, null));
        assertEquals(LocalDate.of(2027, 1, 13), table.get(0).getAccessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 12), table.get(0).getAccessEndsOn());

        WinterOrderDtos.Schedule first = at(Instant.parse("2027-01-13T01:00:00Z")).mine(userId).schedule();
        assertEquals(1, first.day());
        assertEquals(4, first.weeks().size());
        assertEquals("SN", first.weeks().get(0).storyId());
        assertNull(first.weeks().get(1).storyId());
        assertTrue(first.weeks().get(0).steps().get(0).open());
        assertEquals(WinterAdventure.Step.TALK, first.next().step());
        assertEquals(LocalDate.of(2027, 1, 15), first.next().opensOn());

        // 3일 차에 대화, 6일 차에 리포트, 8일 차에 2주차 그림책.
        WinterOrderDtos.Schedule third = at(Instant.parse("2027-01-15T00:00:00Z")).mine(userId).schedule();
        assertEquals(3, third.day());
        assertTrue(third.weeks().get(0).steps().get(1).open());
        assertEquals(WinterAdventure.Step.CREATE, third.next().step());
        WinterOrderDtos.Schedule eighth = at(Instant.parse("2027-01-20T00:00:00Z")).mine(userId).schedule();
        assertTrue(eighth.weeks().get(0).steps().get(3).open());
        assertTrue(eighth.weeks().get(1).steps().get(0).open());
        assertEquals(new WinterOrderDtos.NextStep(2, WinterAdventure.Step.TALK, "대화", LocalDate.of(2027, 1, 22)),
                eighth.next());

        // 활동은 28일 차에 다 열리고, 이용권은 한 달째 되는 날 전날(2월 12일, 31일 차)까지 열려 있다.
        WinterOrderDtos.Mine day28 = at(Instant.parse("2027-02-09T14:00:00Z")).mine(userId);
        assertEquals(28, day28.schedule().day());
        assertNull(day28.schedule().next());
        WinterOrderDtos.Mine last = at(Instant.parse("2027-02-12T14:00:00Z")).mine(userId);
        assertTrue(last.passOpen());
        assertEquals(31, last.schedule().day());
        WinterOrderDtos.Mine after = at(Instant.parse("2027-02-12T15:00:00Z")).mine(userId);
        assertFalse(after.passOpen());
        // 기간이 끝나도 일정은 남는다. 리포트 목록과 서재 모험록이 이걸로 주차를 그린다. 몇 일 차는 기간 밖이라 null이다.
        assertNotNull(after.schedule());
        assertNull(after.schedule().day());
        assertEquals(LocalDate.of(2027, 2, 12), after.schedule().endsOn());
        assertEquals(4, after.schedule().weeks().size());
    }

    @Test
    void scheduleIsOnlyShownWhileThePassIsOpen() {
        WinterOrderService service = at(REGULAR_TIME);
        service.place(userId, agreed());
        assertNull(service.mine(userId).schedule());
    }

    @Test
    void managerCanMoveTheFirstDayOfAnOpenPass() {
        UUID id = paidOn(REGULAR_TIME);
        WinterOrderService service = at(REGULAR_TIME);
        WinterOrderDtos.AdminItem item = service.adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.SET_START, WinterOrderStatus.PAID, "QA 7일 차 확인", LocalDate.of(2026, 12, 30)));
        assertEquals(LocalDate.of(2026, 12, 30), item.accessStartsOn());
        assertEquals(LocalDate.of(2027, 1, 29), item.accessEndsOn());
        assertEquals(7, service.mine(userId).schedule().day());

        ApiException noDate = assertThrows(ApiException.class, () -> service.adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.SET_START, WinterOrderStatus.PAID, null, null)));
        assertEquals(ErrorCode.VALIDATION_FAILED, noDate.code());
    }

    @Test
    void firstDayCannotBeMovedBeforePayment() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        ApiException error = assertThrows(ApiException.class, () -> service.adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.SET_START, WinterOrderStatus.PENDING, null, LocalDate.of(2027, 1, 5))));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, error.code());
    }

    @Test
    void todayListShowsTheDayAndWhatOpenedToday() {
        paidOn(Instant.parse("2027-01-13T01:00:00Z"));
        when(repo.findInUse(anyString(), any(), any())).thenAnswer(i -> table.stream()
                .filter(r -> WinterOrderStatus.PASS_OPEN.contains(r.getStatus())).toList());
        when(users.findAllById(any())).thenReturn(List.of(parent));
        WinterOrderDtos.TodayList list = at(Instant.parse("2027-01-15T00:00:00Z")).adminToday();
        assertEquals(LocalDate.of(2027, 1, 15), list.today());
        assertEquals(1, list.items().size());
        assertEquals(3, list.items().get(0).day());
        assertEquals(List.of("1주차 대화"), list.items().get(0).openedToday());
        assertFalse(list.items().get(0).qaAccount());
        WinterOrderDtos.TodayList quiet = at(Instant.parse("2027-01-16T00:00:00Z")).adminToday();
        assertEquals(List.of(), quiet.items().get(0).openedToday());
    }

    @Test
    void placeOutsideTheWindowIs409ButQaAccountsCanOrder() {
        ApiException before = assertThrows(ApiException.class,
                () -> at(Instant.parse("2026-12-27T14:59:59Z")).place(userId, agreed()));
        assertEquals(ErrorCode.WINTER_ORDER_CLOSED, before.code());
        assertEquals("그림책 모험대는 12월 28일부터 구매할 수 있어요.", before.getMessage());
        ApiException after = assertThrows(ApiException.class,
                () -> at(Instant.parse("2027-01-17T15:00:00Z")).place(userId, agreed()));
        assertEquals(ErrorCode.WINTER_ORDER_CLOSED, after.code());
        assertEquals("그림책 모험대 1기 구매가 마감됐어요.", after.getMessage());

        parent.setQaTestAccount(true);
        WinterOrderDtos.PlaceResult qa = at(Instant.parse("2026-12-27T14:59:59Z")).place(userId, agreed());
        assertTrue(qa.created());
        // QA 계정에는 입금 안내 메일을 보내지 않는다.
        verify(mailer, never()).sendPlaced(any(), anyString());
    }

    @Test
    void placeNeedsTermsAndAParentAccount() {
        ApiException terms = assertThrows(ApiException.class,
                () -> at(REGULAR_TIME).place(userId, new WinterOrderDtos.PlaceRequest(false)));
        assertEquals(ErrorCode.VALIDATION_FAILED, terms.code());

        parent.setRole(Role.TUTOR);
        ApiException tutor = assertThrows(ApiException.class, () -> at(REGULAR_TIME).place(userId, agreed()));
        assertEquals(ErrorCode.FORBIDDEN, tutor.code());
        assertTrue(table.isEmpty());
    }

    @Test
    void placeCreatesAPendingOrderWithDeadlineAndMail() {
        preregistered();
        WinterOrderDtos.PlaceResult result = at(REGULAR_TIME).place(userId, agreed());
        assertTrue(result.created());
        WinterOrderDtos.Order order = result.order();
        assertEquals("W0101", order.orderNo());
        assertEquals(WinterOrderStatus.PENDING, order.status());
        assertEquals(19900, order.amount());
        assertEquals(5000, order.discount());
        assertEquals(WinterCohort.REGULAR, order.cohort());
        assertEquals(OffsetDateTime.parse("2027-01-06T12:00+09:00"), order.depositDeadlineAt());
        assertTrue(result.bank().ready());
        assertEquals("큐스토리은행", result.bank().bankName());
        assertNotNull(table.get(0).getPreregId());
        verify(mailer).sendPlaced(any(), anyString());
    }

    @Test
    void secondPlaceReturnsTheWaitingOrder() {
        WinterOrderService service = at(REGULAR_TIME);
        WinterOrderDtos.PlaceResult first = service.place(userId, agreed());
        WinterOrderDtos.PlaceResult again = service.place(userId, agreed());
        assertFalse(again.created());
        assertEquals(first.order().id(), again.order().id());
        assertEquals(1, table.size());
        verify(mailer, times(1)).sendPlaced(any(), anyString());
    }

    @Test
    void placeAfterPaidIs409() {
        WinterOrderService service = at(REGULAR_TIME);
        service.place(userId, agreed());
        table.get(0).setStatus(WinterOrderStatus.PAID);
        ApiException exists = assertThrows(ApiException.class, () -> service.place(userId, agreed()));
        assertEquals(ErrorCode.WINTER_ORDER_EXISTS, exists.code());
    }

    @Test
    void withoutBankSettingsOrdersWorkButBankIsNotReadyAndNoMail() {
        WinterOrderDtos.PlaceResult result = noBankAt(REGULAR_TIME).place(userId, agreed());
        assertTrue(result.created());
        assertFalse(result.bank().ready());
        assertNull(result.bank().accountNumber());
        verify(mailer, never()).sendPlaced(any(), anyString());
    }

    @Test
    void overdueOrderExpiresOnReadAndANewOrderCanBePlaced() {
        at(REGULAR_TIME).place(userId, agreed());
        Instant later = REGULAR_TIME.plusSeconds(24 * 3600);
        WinterOrderDtos.Mine mine = at(later).mine(userId);
        assertEquals(WinterOrderStatus.EXPIRED, mine.order().status());
        assertNotNull(mine.bank());
        assertFalse(mine.passOpen());
        assertNull(mine.schedule());

        WinterOrderDtos.PlaceResult again = at(later).place(userId, agreed());
        assertTrue(again.created());
        assertEquals("W0102", again.order().orderNo());
    }

    @Test
    void schedulerExpiresOnlyPendingOrdersPastTheDeadline() {
        at(REGULAR_TIME).place(userId, agreed());
        at(REGULAR_TIME.plusSeconds(3600)).expireOverdue();
        assertEquals(WinterOrderStatus.PENDING, table.get(0).getStatus());
        at(REGULAR_TIME.plusSeconds(24 * 3600 + 1)).expireOverdue();
        assertEquals(WinterOrderStatus.EXPIRED, table.get(0).getStatus());
    }

    @Test
    void depositCheckNeedsANameAndMovesToChecking() {
        WinterOrderService service = at(REGULAR_TIME);
        service.place(userId, agreed());
        ApiException noName = assertThrows(ApiException.class,
                () -> service.requestCheck(userId, new WinterOrderDtos.CheckRequest("  ", null, null)));
        assertEquals(ErrorCode.VALIDATION_FAILED, noName.code());

        WinterOrderDtos.Mine mine = service.requestCheck(userId,
                new WinterOrderDtos.CheckRequest(" 김큐스 ", "1월 5일 오후 1시", "19,900"));
        assertEquals(WinterOrderStatus.CHECKING, mine.order().status());
        assertEquals("김큐스", table.get(0).getDepositorName());
        // 확인 중인 주문은 입금 기한이 지나도 저절로 사라지지 않는다.
        at(REGULAR_TIME.plusSeconds(48 * 3600)).expireOverdue();
        assertEquals(WinterOrderStatus.CHECKING, table.get(0).getStatus());
    }

    @Test
    void parentCanCancelBeforePayingOnly() {
        WinterOrderService service = at(REGULAR_TIME);
        service.place(userId, agreed());
        assertEquals(WinterOrderStatus.CANCELED, service.cancel(userId).order().status());
        ApiException twice = assertThrows(ApiException.class, () -> service.cancel(userId));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, twice.code());
    }

    @Test
    void adminConfirmStillSucceedsWhenTheNoticeFails() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        org.mockito.Mockito.doThrow(new RuntimeException("db down")).when(notifications)
                .publish(any(), anyString(), anyString(), anyString(), anyString(), anyString());
        WinterOrderDtos.AdminItem item = service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, "국민 김큐스", null));
        assertEquals(WinterOrderStatus.PAID, item.status());
        verify(mailer).sendPaid(any());
    }

    @Test
    void adminConfirmOpensThePassAndSendsMail() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        WinterOrderDtos.AdminItem item = service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, "국민 김큐스", null));
        assertEquals(WinterOrderStatus.PAID, item.status());
        assertEquals(managerId, table.get(0).getConfirmedBy());
        assertEquals("국민 김큐스", table.get(0).getAdminNote());
        verify(mailer).sendPaid(any());
        verify(notifications).publish(eq(userId), eq("winter-paid"), anyString(), anyString(), eq("/winter?step=buy"),
                eq("winter-paid:" + id));

        WinterOrderDtos.Mine mine = service.mine(userId);
        assertTrue(mine.passOpen());
        assertNull(mine.bank());
        assertTrue(service.passOpen(userId));
        // 이용 기간이 끝나면 이용권도 닫힌다.
        assertTrue(at(Instant.parse("2027-02-04T14:00:00Z")).passOpen(userId));
        assertFalse(at(Instant.parse("2027-02-04T15:00:00Z")).passOpen(userId));
    }

    @Test
    void adminActionWithAStaleStatusIs409() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        ApiException stale = assertThrows(ApiException.class, () -> service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.CHECKING, null, null)));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, stale.code());
        ApiException refundUnpaid = assertThrows(ApiException.class, () -> service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.REFUND, WinterOrderStatus.PENDING, null, null)));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, refundUnpaid.code());
    }

    @Test
    void lateDepositOnAnExpiredOrderCanBeConfirmedUnlessANewOrderExists() {
        at(REGULAR_TIME).place(userId, agreed());
        UUID expiredId = table.get(0).getId();
        Instant later = REGULAR_TIME.plusSeconds(25 * 3600);
        at(later).expireOverdue();
        at(later).place(userId, agreed());
        ApiException blocked = assertThrows(ApiException.class, () -> at(later).adminAct(expiredId,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.EXPIRED, null, null)));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, blocked.code());

        at(later).cancel(userId);
        WinterOrderDtos.AdminItem paid = at(later).adminAct(expiredId,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.EXPIRED, null, null));
        assertEquals(WinterOrderStatus.PAID, paid.status());
    }

    /** 운영 설정과 같은 마감(1월 12일 0시 KST)으로 만든 서비스. */
    private WinterOrderService closingAt(Instant now) {
        WinterOrderService.Settings base = settings("큐스토리은행");
        WinterOrderService.Settings real = new WinterOrderService.Settings(base.opensAt(),
                Instant.parse("2027-01-11T15:00:00Z"), base.encoreFrom(), base.regularStartsOn(), LocalDate.of(2027, 2, 3),
                LocalDate.of(2027, 1, 11), LocalDate.of(2027, 2, 10), 24900, 5000, 24, "큐스토리은행", "000-0000-0000",
                "(주)큐스토리", 59900, 10000);
        return new WinterOrderService(repo, users, children, prereg, access, mailer, adventureAt(now), notifications, txManager,
                real, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void lastMinuteOrderKeepsItsDiscountAndCanBeConfirmedAfterTheSaleCloses() {
        preregistered();
        // 1월 11일 23시 59분(KST)에 주문한다. 입금 기한은 마감과 상관없이 24시간 뒤다.
        Instant lastMinute = Instant.parse("2027-01-11T14:59:00Z");
        WinterOrderDtos.Order order = closingAt(lastMinute).place(userId, agreed()).order();
        assertEquals(OffsetDateTime.parse("2027-01-12T23:59+09:00"), order.depositDeadlineAt());
        assertEquals(19900, order.amount());

        // 1월 12일 0시에 들어온 새 주문은 막힌다. 같은 계정의 입금 대기 주문은 그대로 있다.
        UUID otherUser = UUID.randomUUID();
        when(users.findById(otherUser)).thenReturn(Optional.of(
                AppUser.builder().id(otherUser).role(Role.PARENT).loginId("parent02").email("p2@example.com").build()));
        ApiException closed = assertThrows(ApiException.class,
                () -> closingAt(Instant.parse("2027-01-11T15:00:00Z")).place(otherUser, agreed()));
        assertEquals(1, table.size());
        assertNotNull(closed.code());

        // 기한 안에 입금했고 관리자가 1월 13일에 확인해도 할인가와 이용권이 그대로 열린다. 1일 차는 확인한 날이다.
        table.get(0).setStatus(WinterOrderStatus.CHECKING);
        Instant jan13 = Instant.parse("2027-01-13T01:00:00Z");
        closingAt(jan13).expireOverdue();
        assertEquals(WinterOrderStatus.CHECKING, table.get(0).getStatus());
        WinterOrderDtos.AdminItem paid = closingAt(jan13).adminAct(order.id(),
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.CHECKING, null, null));
        assertEquals(WinterOrderStatus.PAID, paid.status());
        assertEquals(19900, paid.amount());
        assertEquals(5000, paid.discount());
        assertEquals(LocalDate.of(2027, 1, 13), paid.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 12), paid.accessEndsOn());
        assertTrue(closingAt(jan13).passOpen(userId));
        verify(mailer, times(1)).sendPaid(any());
    }

    @Test
    void confirmBeforeJanuaryFourthRunsFromJanuaryFourthToFebruaryThird() {
        WinterOrderService service = at(Instant.parse("2026-12-30T03:00:00Z"));
        UUID id = service.place(userId, agreed()).order().id();
        WinterOrderDtos.AdminItem paid = service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null, null));
        assertEquals(LocalDate.of(2027, 1, 4), paid.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 3), paid.accessEndsOn());
    }

    @Test
    void refundRequestKeepsThePassUntilAdminRefunds() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null, null));
        WinterOrderDtos.Mine requested = service.requestRefund(userId);
        assertEquals(WinterOrderStatus.REFUND_REQUESTED, requested.order().status());
        assertTrue(requested.passOpen());

        service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.REFUND, WinterOrderStatus.REFUND_REQUESTED, null, null));
        assertEquals(WinterOrderStatus.REFUNDED, table.get(0).getStatus());
        assertFalse(service.passOpen(userId));
    }

    @Test
    void mineBeforeOrderingIsEmpty() {
        WinterOrderDtos.Mine mine = at(REGULAR_TIME).mine(userId);
        assertNull(mine.order());
        assertNull(mine.bank());
        assertFalse(mine.passOpen());
    }

    @Test
    void mailFormatsAreKorean() {
        assertEquals("19,900원", WinterOrderMailer.won(19900));
        assertEquals("1월 6일 오후 12시",
                WinterOrderMailer.deadline(OffsetDateTime.parse("2027-01-06T12:00+09:00").toZonedDateTime()));
        assertEquals("1월 6일 오전 9시 30분",
                WinterOrderMailer.deadline(OffsetDateTime.parse("2027-01-06T09:30+09:00").toZonedDateTime()));
        assertEquals("2027. 1. 4 – 2. 3", WinterOrderMailer.period(LocalDate.of(2027, 1, 4), LocalDate.of(2027, 2, 3)));
    }

    // ---------------------------------------------------------------- 관리자 이용권 부여

    private static WinterOrderDtos.AdminGrant grant(String product, String note, LocalDate startsOn, UUID expected) {
        return new WinterOrderDtos.AdminGrant(product, note, startsOn, expected);
    }

    @Test
    void managerGrantsAPaidPassBeforeTheSeasonStarts() {
        // 12월 28일에 주면 정규반 시작일(1월 4일)이 1일 차다. 주문 기간 전이어도 줄 수 있다.
        WinterOrderService service = at(Instant.parse("2026-12-28T03:00:00Z"));
        WinterOrderDtos.AdminItem item = service.adminGrant(userId, grant("basic", "인터뷰 참여 감사", null, null));
        assertEquals(WinterOrderStatus.PAID, item.status());
        assertEquals("BASIC", item.product());
        // 사전 신청 내역이 없으니 정가로 기록한다(12-29 피그마 기준).
        assertEquals(24900, item.amount());
        assertEquals(0, item.discount());
        assertEquals(LocalDate.of(2027, 1, 4), item.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 3), item.accessEndsOn());
        assertEquals("admin", item.entryFrom());
        assertEquals("관리자 부여: 인터뷰 참여 감사", item.adminNote());
        WinterOrder row = table.get(0);
        assertEquals(managerId, row.getConfirmedBy());
        assertNotNull(row.getPaidAt());
        assertNull(row.getPreregId());
        verify(mailer).sendPaid(row);
        verify(notifications).publish(eq(row.getUserId()), eq("winter-paid"), anyString(), anyString(), anyString(),
                eq("winter-paid:" + row.getId()));
    }

    @Test
    void grantToAPreregisteredParentRecordsTheDiscountAndStartDate() {
        preregistered();
        WinterOrderDtos.AdminItem item = at(REGULAR_TIME).adminGrant(userId,
                grant("PREMIUM", "사전신청 혜택", LocalDate.of(2027, 1, 10), null));
        assertEquals("PREMIUM", item.product());
        assertEquals(10000, item.discount());
        assertEquals(49900, item.amount());
        assertEquals(59900, table.get(0).getListPrice());
        assertNotNull(table.get(0).getPreregId());
        assertEquals(LocalDate.of(2027, 1, 10), item.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 9), item.accessEndsOn());
    }

    @Test
    void grantCancelsAnOrderWaitingForDeposit() {
        UUID pending = at(REGULAR_TIME).place(userId, agreed()).order().id();
        WinterOrderService service = at(REGULAR_TIME.plusSeconds(60));
        WinterOrderDtos.AdminItem item = service.adminGrant(userId, grant("BASIC", "입금 대신 부여", null, pending));
        assertEquals(2, table.size());
        WinterOrder old = table.stream().filter(r -> r.getId().equals(pending)).findFirst().orElseThrow();
        assertEquals(WinterOrderStatus.CANCELED, old.getStatus());
        assertNotNull(old.getCanceledAt());
        assertTrue(old.getAdminNote().startsWith("관리자 부여로 취소"));
        assertEquals(WinterOrderStatus.PAID, item.status());
        assertTrue(service.passOpen(userId));
    }

    @Test
    void grantIsBlockedWhenThePassIsOpenOrTheListIsStale() {
        UUID paid = paidOn(REGULAR_TIME);
        WinterOrderService service = at(REGULAR_TIME);
        ApiException open = assertThrows(ApiException.class,
                () -> service.adminGrant(userId, grant("BASIC", "중복", null, paid)));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, open.code());
        ApiException stale = assertThrows(ApiException.class,
                () -> service.adminGrant(userId, grant("BASIC", "목록이 오래됨", null, null)));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, stale.code());
        assertEquals(1, table.size());
    }

    @Test
    void grantNeedsAReasonAProductAndAParentAccount() {
        WinterOrderService service = at(REGULAR_TIME);
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.adminGrant(userId, grant("BASIC", "  ", null, null))).code());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.adminGrant(userId, grant(null, "사유", null, null))).code());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.adminGrant(userId, grant("GOLD", "사유", null, null))).code());
        parent.setRole(Role.TUTOR);
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.adminGrant(userId, grant("BASIC", "사유", null, null))).code());
        assertTrue(table.isEmpty());
    }

    @Test
    void grantToAQaTestAccountSendsNoMail() {
        parent.setQaTestAccount(true);
        at(REGULAR_TIME).adminGrant(userId, grant("BASIC", "QA", null, null));
        verify(mailer, never()).sendPaid(any());
    }

    @Test
    void testPassIsOnlyForSharedTestParents() {
        at(REGULAR_TIME).ensureTestPass(parent);
        parent.setQaTestAccount(true);
        parent.setRole(Role.TUTOR);
        at(REGULAR_TIME).ensureTestPass(parent);
        at(REGULAR_TIME).ensureTestPass(null);
        assertTrue(table.isEmpty());
    }

    @Test
    void testParentGetsOnePaidPassWithoutMail() {
        parent.setQaTestAccount(true);
        Instant beforeStart = Instant.parse("2026-12-29T03:00:00Z");
        at(beforeStart).ensureTestPass(parent);
        at(beforeStart).ensureTestPass(parent);
        assertEquals(1, table.size());
        WinterOrder row = table.get(0);
        assertEquals(WinterOrderStatus.PAID, row.getStatus());
        assertEquals("BASIC", row.getProduct());
        assertEquals(LocalDate.of(2027, 1, 4), row.getAccessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 3), row.getAccessEndsOn());
        assertEquals("qa-test", row.getEntryFrom());
        assertNull(row.getConfirmedBy());
        verify(mailer, never()).sendPaid(any());
        verify(mailer, never()).sendPlaced(any(), any());
    }

    @Test
    void endedTestPassStartsAgainFromToday() {
        parent.setQaTestAccount(true);
        at(REGULAR_TIME).ensureTestPass(parent);
        Instant later = Instant.parse("2027-03-02T03:00:00Z");
        at(later).ensureTestPass(parent);
        assertEquals(1, table.size());
        assertEquals(LocalDate.of(2027, 3, 2), table.get(0).getAccessStartsOn());
        assertEquals(LocalDate.of(2027, 4, 1), table.get(0).getAccessEndsOn());
    }

    @Test
    void testParentsPendingOrderGivesWayToThePass() {
        parent.setQaTestAccount(true);
        at(REGULAR_TIME).place(userId, agreed());
        at(REGULAR_TIME).ensureTestPass(parent);
        assertEquals(2, table.size());
        assertEquals(WinterOrderStatus.CANCELED, table.get(0).getStatus());
        assertEquals(WinterOrderStatus.PAID, table.get(1).getStatus());
    }

    @Test
    void grantNeedsAManager() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "관리자만", 403));
        assertThrows(ApiException.class, () -> at(REGULAR_TIME).adminGrant(userId, grant("BASIC", "사유", null, null)));
        assertTrue(table.isEmpty());
    }

    @Test
    void managerCanChangeTheProductOfAnOpenPass() {
        preregistered();
        UUID id = paidOn(REGULAR_TIME);
        WinterOrderService service = at(REGULAR_TIME);
        WinterOrderDtos.AdminItem item = service.adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.CHANGE_PRODUCT, WinterOrderStatus.PAID, "프리미엄으로", null, "PREMIUM"));
        assertEquals("PREMIUM", item.product());
        assertEquals(10000, item.discount());
        assertEquals(49900, item.amount());
        assertEquals(59900, table.get(0).getListPrice());

        ApiException same = assertThrows(ApiException.class, () -> service.adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.CHANGE_PRODUCT, WinterOrderStatus.PAID, null, null, "PREMIUM")));
        assertEquals(ErrorCode.VALIDATION_FAILED, same.code());
    }

    @Test
    void changingTheProductKeepsTheListPriceForABuyerWithoutPrereg() {
        UUID id = paidOn(REGULAR_TIME);
        assertNull(table.get(0).getPreregId());
        WinterOrderDtos.AdminItem item = at(REGULAR_TIME).adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.CHANGE_PRODUCT, WinterOrderStatus.PAID, "프리미엄으로", null, "PREMIUM"));
        assertEquals(0, item.discount());
        assertEquals(59900, item.amount());
    }

    @Test
    void productCannotBeChangedBeforePayment() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        ApiException error = assertThrows(ApiException.class, () -> service.adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.CHANGE_PRODUCT, WinterOrderStatus.PENDING, null, null, "PREMIUM")));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, error.code());
    }

    // ---------------------------------------------------------------- 모험책 원고(202)

    private UUID paidPremium() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, premium(ship())).order().id();
        service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null, null));
        return id;
    }

    private static WinterOrderDtos.AdminBookUpdate proof(List<WinterOrderDtos.ProofPage> pages) {
        return new WinterOrderDtos.AdminBookUpdate(WinterOrderDtos.BookStage.PROOF, pages, LocalDate.of(2027, 2, 7), null);
    }

    private static final List<WinterOrderDtos.ProofPage> PAGES = List.of(
            new WinterOrderDtos.ProofPage("표지", "https://cdn.example.com/cover.webp"),
            new WinterOrderDtos.ProofPage("1주차", "https://cdn.example.com/w1.webp"));

    @Test
    void bookIsOnlyOnPremiumOrders() {
        WinterOrderService service = at(REGULAR_TIME);
        assertNull(service.place(userId, agreed()).order().book());
        table.clear();
        WinterOrderDtos.Book book = service.place(userId, premium(ship())).order().book();
        assertNotNull(book);
        assertNull(book.stage());
        assertTrue(book.proofPages().isEmpty());
    }

    @Test
    void adminUploadsProofAndParentConfirms() {
        UUID id = paidPremium();
        WinterOrderService service = at(REGULAR_TIME);
        WinterOrderDtos.AdminItem item = service.adminUpdateBook(id, proof(PAGES));
        assertEquals(WinterOrderDtos.BookStage.PROOF, item.book().stage());
        assertEquals("표지", item.book().proofPages().get(0).label());
        assertEquals(LocalDate.of(2027, 2, 7), item.book().proofDueOn());

        WinterOrderDtos.Mine mine = service.confirmBookProof(userId);
        assertEquals(WinterOrderDtos.BookStage.PRINTING, mine.order().book().stage());
        assertNotNull(mine.order().book().proofConfirmedAt());
        // 두 번 눌러도 그대로다.
        assertEquals(WinterOrderDtos.BookStage.PRINTING, service.confirmBookProof(userId).order().book().stage());
        // 인쇄를 시작하면 배송지는 화면에서 못 바꾼다.
        ApiException locked = assertThrows(ApiException.class, () -> service.updateShipping(userId, ship()));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, locked.code());
    }

    @Test
    void confirmNeedsProofStageWithPages() {
        UUID id = paidPremium();
        WinterOrderService service = at(REGULAR_TIME);
        assertEquals(ErrorCode.WINTER_ORDER_STATE,
                assertThrows(ApiException.class, () -> service.confirmBookProof(userId)).code());
        service.adminUpdateBook(id, proof(List.of()));
        assertEquals(ErrorCode.WINTER_ORDER_STATE,
                assertThrows(ApiException.class, () -> service.confirmBookProof(userId)).code());
    }

    @Test
    void fixNoteSendsTheBookBackToEditing() {
        UUID id = paidPremium();
        WinterOrderService service = at(REGULAR_TIME);
        service.adminUpdateBook(id, proof(PAGES));
        assertEquals("고칠 곳을 적어 주세요.", reject(() -> service.sendBookFix(userId, new WinterOrderDtos.BookFixRequest("  "))));
        assertEquals("고칠 곳을 적어 주세요.", reject(() -> service.sendBookFix(userId, null)));
        reject(() -> service.sendBookFix(userId, new WinterOrderDtos.BookFixRequest("가".repeat(1001))));

        WinterOrderDtos.Book book = service.sendBookFix(userId, new WinterOrderDtos.BookFixRequest(" 3쪽 이름 ")).order().book();
        assertEquals(WinterOrderDtos.BookStage.EDITING, book.stage());
        assertEquals("3쪽 이름", book.proofNote());
        assertNotNull(book.proofNotedAt());
        assertEquals("3쪽 이름", WinterOrderService.adminView(table.get(0)).book().proofNote());
        // 편집 중에는 다시 보낼 수 없다.
        assertEquals(ErrorCode.WINTER_ORDER_STATE, assertThrows(ApiException.class,
                () -> service.sendBookFix(userId, new WinterOrderDtos.BookFixRequest("또"))).code());
    }

    @Test
    void bookActionsNeedAPaidPremiumOrder() {
        WinterOrderService service = at(REGULAR_TIME);
        service.place(userId, premium(ship()));
        assertEquals(ErrorCode.WINTER_ORDER_STATE,
                assertThrows(ApiException.class, () -> service.confirmBookProof(userId)).code());
        table.clear();
        UUID basic = paidOn(REGULAR_TIME);
        assertEquals(ErrorCode.WINTER_ORDER_STATE,
                assertThrows(ApiException.class, () -> service.adminUpdateBook(basic, proof(PAGES))).code());
    }

    @Test
    void adminProofPagesAreChecked() {
        UUID id = paidPremium();
        WinterOrderService service = at(REGULAR_TIME);
        reject(() -> service.adminUpdateBook(id, proof(List.of(new WinterOrderDtos.ProofPage("표지", "http://x.com/a.png")))));
        reject(() -> service.adminUpdateBook(id, proof(List.of(new WinterOrderDtos.ProofPage(" ", "https://x.com/a.png")))));
        reject(() -> service.adminUpdateBook(id, proof(java.util.Collections.nCopies(41,
                new WinterOrderDtos.ProofPage("쪽", "https://x.com/a.png")))));
        reject(() -> service.adminUpdateBook(id, null));
        // 새 원고를 올리면 지난 확정은 지워진다.
        service.adminUpdateBook(id, proof(PAGES));
        service.confirmBookProof(userId);
        WinterOrderDtos.AdminItem again = service.adminUpdateBook(id, proof(PAGES));
        assertNull(again.book().proofConfirmedAt());
        assertEquals(WinterOrderDtos.BookStage.PROOF, again.book().stage());
    }
}
