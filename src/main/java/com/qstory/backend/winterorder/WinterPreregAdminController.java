package com.qstory.backend.winterorder;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면 사전신청 목록. 권한은 서비스에서 확인한다(관리자만). includeCanceled를 켜면 취소한 신청도 보인다. */
@RestController
public class WinterPreregAdminController {

    private final WinterPreregAdminService service;

    public WinterPreregAdminController(WinterPreregAdminService service) {
        this.service = service;
    }

    @GetMapping("/v1/admin/winter-preregs")
    public WinterOrderDtos.AdminPreregList list(@RequestParam(defaultValue = "false") boolean includeCanceled) {
        return service.list(includeCanceled);
    }
}
