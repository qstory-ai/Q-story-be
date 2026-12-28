package com.qstory.backend.winterorder;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 이용권 화면 "모험대 이용권" 탭의 목록. 주문 관리와 같은 관리자(QaAccessService.requireManager)만 본다.
 * 이용권을 주는 일(WinterOrderService.adminGrant)과 1일 차·상품 바꾸기, 끝내기(WinterOrderService.adminAct)는 주문 서비스가 한다.
 */
@Service
public class WinterPassAdminService {

    private final WinterPassAdminRepository passes;
    private final WinterOrderRepository orders;
    private final WinterOrderService service;
    private final QaAccessService access;
    private final Clock clock;

    @Autowired
    public WinterPassAdminService(WinterPassAdminRepository passes, WinterOrderRepository orders,
            WinterOrderService service, QaAccessService access) {
        this(passes, orders, service, access, Clock.systemUTC());
    }

    WinterPassAdminService(WinterPassAdminRepository passes, WinterOrderRepository orders, WinterOrderService service,
            QaAccessService access, Clock clock) {
        this.passes = passes;
        this.orders = orders;
        this.service = service;
        this.access = access;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public WinterOrderDtos.AdminPassPage list(String query, int page) {
        access.requireManager();
        if (page < 0) throw invalid("올바른 페이지를 요청해 주세요.");
        if (query != null && query.length() > WinterOrderService.MAX_TEXT) throw invalid("검색어는 100자까지 쓸 수 있어요.");
        List<WinterPassAdminRepository.Row> rows = passes.search(WinterPreregService.EVENT_CODE, query, page);
        boolean hasNext = rows.size() > WinterPassAdminRepository.PAGE_SIZE;
        List<WinterPassAdminRepository.Row> shown = rows.stream().limit(WinterPassAdminRepository.PAGE_SIZE).toList();
        List<UUID> ids = shown.stream().map(WinterPassAdminRepository.Row::orderId).filter(Objects::nonNull).toList();
        Map<UUID, WinterOrder> byId = ids.isEmpty() ? Map.of()
                : orders.findAllById(ids).stream().collect(Collectors.toMap(WinterOrder::getId, Function.identity()));
        LocalDate today = LocalDate.ofInstant(clock.instant(), WinterOrderService.KST);
        List<WinterOrderDtos.AdminPassItem> items = shown.stream().map(row -> {
            WinterOrder order = row.orderId() == null ? null : byId.get(row.orderId());
            boolean open = order != null && WinterOrderService.passOpen(order, today);
            return new WinterOrderDtos.AdminPassItem(row.userId(), row.name(), row.detail(), row.qaTestAccount(),
                    row.prereg(), open, order == null ? null : WinterOrderService.adminView(order));
        }).toList();
        return new WinterOrderDtos.AdminPassPage(items, hasNext, service.adminPrices());
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }
}
