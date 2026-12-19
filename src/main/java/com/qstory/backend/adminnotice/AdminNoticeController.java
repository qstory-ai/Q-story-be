package com.qstory.backend.adminnotice;

import com.qstory.backend.adminmail.MailAudience;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면 앱 알림. 권한은 서비스에서 확인한다(관리자만). */
@RestController
public class AdminNoticeController {

    private final AdminNoticeService service;

    public AdminNoticeController(AdminNoticeService service) {
        this.service = service;
    }

    @GetMapping("/v1/admin/notices/audience")
    public AdminNoticeService.Audience audience() {
        return service.audience();
    }

    public record TestRequest(String title, String body, MailAudience audience, NoticeLink link) {}

    /** 관리자 본인 계정에 한 건 보낸다. */
    @PostMapping("/v1/admin/notices/test")
    public AdminNoticeService.TestResult test(@RequestBody TestRequest request) {
        return service.sendTest(request.title(), request.body(), request.audience(), request.link());
    }

    public record SendRequest(String title, String body, MailAudience audience, NoticeLink link, Integer confirmCount) {}

    @PostMapping("/v1/admin/notices/campaigns")
    public AdminNoticeService.Started send(@RequestBody SendRequest request) {
        return service.startCampaign(request.title(), request.body(), request.audience(), request.link(), request.confirmCount());
    }

    @GetMapping("/v1/admin/notices/campaigns")
    public List<AdminNoticeRepository.Campaign> campaigns() {
        return service.campaigns();
    }
}
