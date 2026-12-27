package com.qstory.backend.winterorder;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면 모험대 주문 관리. 통장을 보고 입금 확인, 취소, 환불을 누른다. 권한은 서비스에서 확인한다(관리자만). */
@RestController
public class WinterOrderAdminController {

    private final WinterOrderService service;

    public WinterOrderAdminController(WinterOrderService service) {
        this.service = service;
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
}
