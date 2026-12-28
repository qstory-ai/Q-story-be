package com.qstory.backend.winterorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 모험대 이용권 탭 목록: 최근 주문 붙이기, 이용권 열림 판단, 금액 미리보기, 관리자만. */
class WinterPassAdminServiceTest {

    private final WinterPassAdminRepository passes = mock(WinterPassAdminRepository.class);
    private final WinterOrderRepository orders = mock(WinterOrderRepository.class);
    private final WinterOrderService orderService = mock(WinterOrderService.class);
    private final QaAccessService access = mock(QaAccessService.class);

    private WinterPassAdminService at(String instant) {
        return new WinterPassAdminService(passes, orders, orderService, access,
                Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    private static WinterOrder order(WinterOrderStatus status, LocalDate start) {
        WinterOrder o = new WinterOrder();
        o.setId(UUID.randomUUID());
        o.setOrderNo("W0101");
        o.setStatus(status);
        o.setProduct("BASIC");
        o.setCohort(WinterCohort.REGULAR);
        o.setAccessStartsOn(start);
        o.setAccessEndsOn(WinterAdventure.lastDay(start));
        o.setCreatedAt(Instant.parse("2027-01-04T00:00:00Z"));
        return o;
    }

    @Test
    void listAttachesTheLatestOrderAndWhetherThePassIsOpen() {
        WinterOrder paid = order(WinterOrderStatus.PAID, LocalDate.of(2027, 1, 4));
        WinterOrder pending = order(WinterOrderStatus.PENDING, LocalDate.of(2027, 1, 4));
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        when(passes.search(WinterPreregService.EVENT_CODE, "kim", 0)).thenReturn(List.of(
                new WinterPassAdminRepository.Row(a, "김보호", "kim01 · kim@example.com", false, true, paid.getId()),
                new WinterPassAdminRepository.Row(b, "김대기", "kim02", false, false, pending.getId()),
                new WinterPassAdminRepository.Row(c, "김없음", "kim03", true, false, null)));
        when(orders.findAllById(any())).thenReturn(List.of(paid, pending));
        List<WinterOrderDtos.ProductPrice> prices = List.of(new WinterOrderDtos.ProductPrice("BASIC", 24900, 5000, 19900));
        when(orderService.adminPrices()).thenReturn(prices);

        WinterOrderDtos.AdminPassPage page = at("2027-01-10T03:00:00Z").list("kim", 0);
        assertFalse(page.hasNext());
        assertEquals(prices, page.products());
        assertTrue(page.items().get(0).passOpen());
        assertTrue(page.items().get(0).prereg());
        assertEquals("W0101", page.items().get(0).order().orderNo());
        assertFalse(page.items().get(1).passOpen());
        assertEquals(WinterOrderStatus.PENDING, page.items().get(1).order().status());
        assertNull(page.items().get(2).order());
        assertTrue(page.items().get(2).qaTestAccount());

        // 28일 차가 지나면 PAID여도 닫혀 있다.
        assertTrue(at("2027-02-03T03:00:00Z").list("kim", 0).items().get(0).passOpen());
        assertFalse(at("2027-02-04T03:00:00Z").list("kim", 0).items().get(0).passOpen());
    }

    @Test
    void listShowsFiftyAndSaysThereIsMore() {
        List<WinterPassAdminRepository.Row> rows = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            rows.add(new WinterPassAdminRepository.Row(UUID.randomUUID(), "보호자" + i, null, false, false, null));
        }
        when(passes.search(anyString(), any(), anyInt())).thenReturn(rows);
        WinterOrderDtos.AdminPassPage page = at("2027-01-10T03:00:00Z").list(null, 1);
        assertEquals(50, page.items().size());
        assertTrue(page.hasNext());
        verify(passes).search(eq(WinterPreregService.EVENT_CODE), eq(null), eq(1));
        verify(orders, never()).findAllById(any());
    }

    @Test
    void listNeedsAManagerAndAValidPage() {
        WinterPassAdminService service = at("2027-01-10T03:00:00Z");
        assertEquals(ErrorCode.VALIDATION_FAILED,
                assertThrows(ApiException.class, () -> service.list(null, -1)).code());
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "관리자만", 403));
        assertThrows(ApiException.class, () -> service.list(null, 0));
        verify(passes, never()).search(anyString(), any(), anyInt());
    }
}
