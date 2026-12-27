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
        return new WinterOrderService.Settings(Instant.parse("2027-01-03T15:00:00Z"),
                Instant.parse("2027-01-17T15:00:00Z"), ENCORE_TIME, LocalDate.of(2027, 1, 4), LocalDate.of(2027, 2, 3),
                LocalDate.of(2027, 1, 11), LocalDate.of(2027, 2, 10), 24900, 5000, 24, bankName, "000-0000-0000",
                "(주)큐스토리");
    }

    private WinterOrderService at(Instant now) {
        return new WinterOrderService(repo, users, prereg, access, mailer, txManager, settings("큐스토리은행"),
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private WinterOrderService noBankAt(Instant now) {
        return new WinterOrderService(repo, users, prereg, access, mailer, txManager, settings(""),
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private static boolean active(WinterOrder row) {
        return WinterOrderStatus.ACTIVE.contains(row.getStatus());
    }

    @BeforeEach
    void setUp() {
        parent = AppUser.builder().id(userId).role(Role.PARENT).loginId("parent01").email("Parent@Example.com").build();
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
    void quoteBeforePreregShowsListPriceAndRegularCohort() {
        WinterOrderDtos.Quote quote = at(REGULAR_TIME).quote(userId);
        assertTrue(quote.open());
        assertEquals(24900, quote.listPrice());
        assertEquals(0, quote.discount());
        assertEquals(24900, quote.amount());
        assertFalse(quote.preregApplied());
        assertEquals("parent@example.com", quote.accountEmail());
        assertEquals(WinterCohort.REGULAR, quote.cohort());
        assertEquals(LocalDate.of(2027, 1, 4), quote.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 3), quote.accessEndsOn());
        assertEquals(24, quote.depositHours());
        assertEquals("2027-01-04T00:00+09:00", quote.opensAt().toString());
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
        assertEquals(LocalDate.of(2027, 1, 11), encore.accessStartsOn());
        assertEquals(LocalDate.of(2027, 2, 10), encore.accessEndsOn());
    }

    @Test
    void placeOutsideTheWindowIs409ButQaAccountsCanOrder() {
        ApiException before = assertThrows(ApiException.class,
                () -> at(Instant.parse("2026-12-30T03:00:00Z")).place(userId, agreed()));
        assertEquals(ErrorCode.WINTER_ORDER_CLOSED, before.code());
        assertEquals("그림책 모험대는 1월 4일부터 구매할 수 있어요.", before.getMessage());
        ApiException after = assertThrows(ApiException.class,
                () -> at(Instant.parse("2027-01-17T15:00:00Z")).place(userId, agreed()));
        assertEquals(ErrorCode.WINTER_ORDER_CLOSED, after.code());
        assertEquals("그림책 모험대 1기 구매가 마감됐어요.", after.getMessage());

        parent.setQaTestAccount(true);
        WinterOrderDtos.PlaceResult qa = at(Instant.parse("2026-12-30T03:00:00Z")).place(userId, agreed());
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
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, "국민 김큐스"));
        assertEquals(WinterOrderStatus.PAID, item.status());
        assertEquals(managerId, table.get(0).getConfirmedBy());
        assertEquals("국민 김큐스", table.get(0).getAdminNote());
        verify(mailer).sendPaid(any());

        WinterOrderDtos.Mine mine = service.mine(userId);
        assertTrue(mine.passOpen());
        assertNull(mine.bank());
        assertTrue(service.passOpen(userId));
        // 이용 기간이 끝나면 이용권도 닫힌다.
        assertFalse(at(Instant.parse("2027-02-03T15:00:00Z")).passOpen(userId));
    }

    @Test
    void adminActionWithAStaleStatusIs409() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        ApiException stale = assertThrows(ApiException.class, () -> service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.CHECKING, null)));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, stale.code());
        ApiException refundUnpaid = assertThrows(ApiException.class, () -> service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.REFUND, WinterOrderStatus.PENDING, null)));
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
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.EXPIRED, null)));
        assertEquals(ErrorCode.WINTER_ORDER_STATE, blocked.code());

        at(later).cancel(userId);
        WinterOrderDtos.AdminItem paid = at(later).adminAct(expiredId,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.EXPIRED, null));
        assertEquals(WinterOrderStatus.PAID, paid.status());
    }

    @Test
    void refundRequestKeepsThePassUntilAdminRefunds() {
        WinterOrderService service = at(REGULAR_TIME);
        UUID id = service.place(userId, agreed()).order().id();
        service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.CONFIRM, WinterOrderStatus.PENDING, null));
        WinterOrderDtos.Mine requested = service.requestRefund(userId);
        assertEquals(WinterOrderStatus.REFUND_REQUESTED, requested.order().status());
        assertTrue(requested.passOpen());

        service.adminAct(id,
                new WinterOrderDtos.AdminAction(WinterOrderDtos.AdminActionType.REFUND, WinterOrderStatus.REFUND_REQUESTED, null));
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
}
