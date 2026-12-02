package com.qstory.backend.identity.controller;

import com.qstory.backend.identity.service.QaAccessService;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class QaAccessController {
    private final QaAccessService service;

    public QaAccessController(QaAccessService service) {
        this.service = service;
    }

    @GetMapping("/v1/qa/access")
    public QaAccessService.Access access() { return service.access(); }

    @PostMapping("/v1/qa/access/request")
    public QaAccessService.Access request() { return service.request(); }

    @GetMapping("/v1/admin/qa/accounts")
    public QaAccessService.Accounts accounts(@RequestParam(defaultValue = "0") int page) {
        return service.accounts(page);
    }

    @PostMapping("/v1/admin/qa/accounts/{id}/review")
    public QaAccessService.Account review(@PathVariable UUID id, @RequestBody QaAccessService.Review request) {
        return service.review(id, request);
    }
}
