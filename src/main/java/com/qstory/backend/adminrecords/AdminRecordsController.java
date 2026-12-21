package com.qstory.backend.adminrecords;

import com.qstory.backend.adminrecords.AdminRecordsRepository.Table;
import com.qstory.backend.adminrecords.AdminRecordsService.Kind;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면 기록 열람(연락처·응답·체험 회차). 권한은 서비스에서 확인한다(관리자만). */
@RestController
public class AdminRecordsController {

    private final AdminRecordsService service;

    public AdminRecordsController(AdminRecordsService service) {
        this.service = service;
    }

    @GetMapping("/v1/admin/records/{kind}")
    public Table list(@PathVariable Kind kind, @RequestParam(required = false) Integer days,
            @RequestParam(defaultValue = "false") boolean allContacts,
            @RequestParam(defaultValue = "false") boolean includeTest) {
        return service.list(kind, days, allContacts, includeTest);
    }

    @GetMapping("/v1/admin/records/sessions/{code}/turns")
    public Table sessionTurns(@PathVariable String code) {
        return service.sessionTurns(code);
    }

    @GetMapping("/v1/admin/records/sessions/{code}/journey")
    public Table sessionJourney(@PathVariable String code) {
        return service.sessionJourney(code);
    }
}
