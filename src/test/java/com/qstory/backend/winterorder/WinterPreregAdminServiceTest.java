package com.qstory.backend.winterorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.winterprereg.WinterPrereg;
import com.qstory.backend.winterprereg.WinterPreregRepository;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 관리자 사전신청 목록: 관리자만, 취소 필터, 이어진 주문 찾기, 1월 4일 메일 대상 숫자. */
class WinterPreregAdminServiceTest {

    private final WinterPreregRepository preregs = mock(WinterPreregRepository.class);
    private final WinterOrderRepository orders = mock(WinterOrderRepository.class);
    private final QaAccessService access = mock(QaAccessService.class);
    private final WinterPreregAdminService service = new WinterPreregAdminService(preregs, orders, access);

    private static WinterPrereg prereg(String email, UUID userId, boolean optIn, Instant canceledAt, String createdAt) {
        WinterPrereg p = new WinterPrereg();
        p.setId(UUID.randomUUID());
        p.setEventCode(WinterPreregService.EVENT_CODE);
        p.setEmail(email);
        p.setUserId(userId);
        p.setProduct("UNDECIDED");
        p.setPurchaseMailOptIn(optIn);
        p.setCreatedAt(Instant.parse(createdAt));
        p.setCanceledAt(canceledAt);
        return p;
    }

    private static WinterOrder order(String no, WinterOrderStatus status, UUID preregId, String email, UUID userId, String createdAt) {
        WinterOrder o = new WinterOrder();
        o.setId(UUID.randomUUID());
        o.setOrderNo(no);
        o.setStatus(status);
        o.setPreregId(preregId);
        o.setAccountEmail(email);
        o.setUserId(userId);
        o.setCreatedAt(Instant.parse(createdAt));
        return o;
    }

    @Test
    void listsActiveByDefaultAndCountsMailTargets() {
        UUID member = UUID.randomUUID();
        WinterPrereg ordered = prereg("a@example.com", member, true, null, "2026-12-28T01:00:00Z");
        WinterPrereg guestOptIn = prereg("b@example.com", null, true, null, "2026-12-28T02:00:00Z");
        WinterPrereg guestOptOut = prereg("c@example.com", null, false, null, "2026-12-28T03:00:00Z");
        WinterPrereg canceled = prereg("d@example.com", null, true, Instant.parse("2026-12-29T00:00:00Z"), "2026-12-28T04:00:00Z");
        when(preregs.findByEventCodeOrderByCreatedAtDesc(WinterPreregService.EVENT_CODE))
                .thenReturn(List.of(canceled, guestOptOut, guestOptIn, ordered));
        when(orders.findByEventCode(WinterPreregService.EVENT_CODE)).thenReturn(List.of(
                order("W0101", WinterOrderStatus.EXPIRED, ordered.getId(), "a@example.com", member, "2027-01-04T01:00:00Z"),
                order("W0102", WinterOrderStatus.PAID, null, "A@Example.com", member, "2027-01-04T02:00:00Z"),
                // 입금 기한이 지난 주문만 있으면 메일 대상에 남는다.
                order("W0103", WinterOrderStatus.EXPIRED, null, "b@example.com", null, "2027-01-04T03:00:00Z")));

        WinterOrderDtos.AdminPreregList list = service.list(false);

        assertEquals(List.of("c@example.com", "b@example.com", "a@example.com"),
                list.items().stream().map(WinterOrderDtos.AdminPreregItem::email).toList());
        WinterOrderDtos.AdminPreregItem a = list.items().get(2);
        assertTrue(a.member());
        assertEquals("W0102", a.orderNo());
        assertEquals(WinterOrderStatus.PAID, a.orderStatus());
        assertEquals("W0103", list.items().get(1).orderNo());
        assertNull(list.items().get(0).orderNo());
        assertEquals(new WinterOrderDtos.AdminPreregSummary(3, 1, 1, 2, 2, 1, 1), list.summary());
    }

    @Test
    void includesCanceledWhenAsked() {
        WinterPrereg canceled = prereg("d@example.com", null, true, Instant.parse("2026-12-29T00:00:00Z"), "2026-12-28T04:00:00Z");
        when(preregs.findByEventCodeOrderByCreatedAtDesc(WinterPreregService.EVENT_CODE)).thenReturn(List.of(canceled));
        when(orders.findByEventCode(WinterPreregService.EVENT_CODE)).thenReturn(List.of());

        WinterOrderDtos.AdminPreregList list = service.list(true);

        assertEquals(1, list.items().size());
        assertFalse(list.items().get(0).canceledAt() == null);
        assertEquals(new WinterOrderDtos.AdminPreregSummary(0, 1, 0, 0, 0, 0, 0), list.summary());
    }

    @Test
    void onlyManagersCanSeeTheList() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "관리자만", 403));
        assertThrows(ApiException.class, () -> service.list(false));
    }
}
