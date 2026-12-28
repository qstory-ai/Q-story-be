package com.qstory.backend.winterorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
        return new WinterOrderService(repo, users, children, prereg, access, mailer, adventureAt(now), txManager, settings("큐스토리은행"),
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private WinterOrderService noBankAt(Instant now) {
        return new WinterOrderService(repo, users, children, prereg, access, mailer, adventureAt(now), txManager, settings(""),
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
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "premium", childId));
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
    void placePremiumWithoutPreregStillGetsTheDiscount() {
        // 1기는 판매 기간 내내 누구나 할인가다(2026-12-28 결정).
        WinterOrderDtos.PlaceResult result = at(REGULAR_TIME).place(userId,
                new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "PREMIUM", childId));
        assertEquals(49900, result.order().amount());
        assertEquals(10000, result.order().discount());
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
    void quoteWithoutPreregShowsTheDiscountAndRegularCohort() {
        WinterOrderDtos.Quote quote = at(REGULAR_TIME).quote(userId);
        assertTrue(quote.open());
        assertEquals(24900, quote.listPrice());
        assertEquals(5000, quote.discount());
        assertEquals(19900, quote.amount());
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
        assertNull(after.schedule());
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
    void adminConfirmOpensThePassAndSendsMail() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        WinterOrderDtos.AdminItem item = service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, "국민 김큐스", null));
        assertEquals(WinterOrderStatus.PAID, item.status());
        assertEquals(managerId, table.get(0).getConfirmedBy());
        assertEquals("국민 김큐스", table.get(0).getAdminNote());
        verify(mailer).sendPaid(any());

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
        assertEquals("2027. 1. 4 ~ 2. 3", WinterOrderMailer.period(LocalDate.of(2027, 1, 4), LocalDate.of(2027, 2, 3)));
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
        assertEquals(19900, item.amount());
        assertEquals(5000, item.discount());
        assertEquals(LocalDate.of(2027, 1, 4), item.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 3), item.accessEndsOn());
        assertEquals("admin", item.entryFrom());
        assertEquals("관리자 부여: 인터뷰 참여 감사", item.adminNote());
        WinterOrder row = table.get(0);
        assertEquals(managerId, row.getConfirmedBy());
        assertNotNull(row.getPaidAt());
        assertNull(row.getPreregId());
        verify(mailer).sendPaid(row);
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
    void changingTheProductKeepsTheDiscountForABuyerWithoutPrereg() {
        UUID id = paidOn(REGULAR_TIME);
        assertNull(table.get(0).getPreregId());
        WinterOrderDtos.AdminItem item = at(REGULAR_TIME).adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.CHANGE_PRODUCT, WinterOrderStatus.PAID, "프리미엄으로", null, "PREMIUM"));
        assertEquals(10000, item.discount());
        assertEquals(49900, item.amount());
    }

    @Test
    void productCannotBeChangedBeforePayment() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        ApiException error = assertThrows(ApiException.class, () -> service.adminAct(id, new WinterOrderDtos.AdminAction(
                WinterOrderDtos.AdminActionType.CHANGE_PRODUCT, WinterOrderStatus.PENDING, null, null, "PREMIUM")));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, error.code());
    }
}
