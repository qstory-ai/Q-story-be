package com.qstory.backend.winterorder;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면 모험대 주문 관리. 통장을 보고 입금 확인, 취소, 환불을 누르고, 보호자 계정에 이용권을 바로 준다. 권한은 서비스에서 확인한다(관리자만). */
@RestController
public class WinterOrderAdminController {

    private final WinterOrderService service;
    private final WinterPassAdminService passes;

    public WinterOrderAdminController(WinterOrderService service, WinterPassAdminService passes) {
        this.service = service;
        this.passes = passes;
    }

    @GetMapping("/v1/admin/winter-orders")
    public WinterOrderDtos.AdminPage list(@RequestParam(required = false) WinterOrderStatus status,
            @RequestParam(required = false) String q, @RequestParam(defaultValue = "0") int page) {
        return service.adminList(status, q, page);
    }

    @GetMapping("/v1/admin/winter-orders/today")
    public WinterOrderDtos.TodayList today() {
        return service.adminToday();
    }

    @PostMapping("/v1/admin/winter-orders/{id}/actions")
    public WinterOrderDtos.AdminItem act(@PathVariable UUID id,
            @RequestBody(required = false) WinterOrderDtos.AdminAction request) {
        return service.adminAct(id, request);
    }

    /** 프리미엄 모험책 단계, 원고, 확인 마감일, 배송 예정일(202). null인 칸은 그대로 둔다. */
    @PutMapping("/v1/admin/winter-orders/{id}/book")
    public WinterOrderDtos.AdminItem updateBook(@PathVariable UUID id,
            @RequestBody(required = false) WinterOrderDtos.AdminBookUpdate request) {
        return service.adminUpdateBook(id, request);
    }

    /** 모험대 이용권 탭. 보호자 계정마다 가장 최근 주문과 이용권이 열려 있는지. */
    @GetMapping("/v1/admin/winter-passes")
    public WinterOrderDtos.AdminPassPage passes(@RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page) {
        return passes.list(q, page);
    }

    /** 보호자 계정에 이용권을 바로 준다(결제 완료 주문을 만든다). */
    @PostMapping("/v1/admin/winter-passes/{userId}/grant")
    public WinterOrderDtos.AdminItem grant(@PathVariable UUID userId,
            @RequestBody(required = false) WinterOrderDtos.AdminGrant request) {
        return service.adminGrant(userId, request);
    }
}
