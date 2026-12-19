package com.qstory.backend.adminsubscription;

import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면 이용권 관리. 권한은 서비스에서 확인한다(관리자만). */
@RestController
public class SubscriptionAdminController {

    private final SubscriptionAdminService service;

    public SubscriptionAdminController(SubscriptionAdminService service) {
        this.service = service;
    }

    @GetMapping("/v1/admin/subscriptions")
    public SubscriptionAdminService.Page<SubscriptionAdminService.Item> search(
            @RequestParam SubscriptionTarget kind, @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page) {
        return service.search(kind, q, page);
    }

    @PostMapping("/v1/admin/subscriptions/{kind}/{id}/changes")
    public SubscriptionAdminService.Item change(@PathVariable SubscriptionTarget kind, @PathVariable UUID id,
            @RequestBody SubscriptionAdminService.Change request) {
        return service.change(kind, id, request);
    }

    @GetMapping("/v1/admin/subscriptions/logs")
    public SubscriptionAdminService.Page<SubscriptionAdminRepository.Log> logs(
            @RequestParam(required = false) SubscriptionTarget kind, @RequestParam(required = false) UUID targetId,
            @RequestParam(defaultValue = "0") int page) {
        return service.logs(kind, targetId, page);
    }
}
