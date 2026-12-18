package com.qstory.backend.adminmail;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 관리자 화면 회원 메일. 권한은 서비스에서 확인한다(관리자만). */
@RestController
public class AdminMailController {

    private final AdminMailService service;

    public AdminMailController(AdminMailService service) {
        this.service = service;
    }

    @GetMapping("/v1/admin/mail/audience")
    public AdminMailService.Audience audience() {
        return service.audience();
    }

    @PostMapping("/v1/admin/mail/test")
    public AdminMailService.TestResult test(@RequestParam String subject, @RequestParam String body,
            @RequestParam(required = false) MailAudience audience,
            @RequestPart(name = "image", required = false) MultipartFile image,
            @RequestParam(defaultValue = "false") boolean useWelcomeImage) {
        return service.sendTest(subject, body, audience, image, useWelcomeImage);
    }

    @PostMapping("/v1/admin/mail/campaigns")
    public AdminMailService.Started send(@RequestParam String subject, @RequestParam String body,
            @RequestParam MailAudience audience, @RequestParam Integer confirmCount,
            @RequestPart(name = "image", required = false) MultipartFile image) {
        return service.startCampaign(subject, body, audience, image, confirmCount);
    }

    @GetMapping("/v1/admin/mail/campaigns")
    public List<AdminMailRepository.Campaign> campaigns() {
        return service.campaigns();
    }

    @GetMapping("/v1/admin/mail/templates/welcome")
    public AdminMailService.WelcomeTemplate welcome() {
        return service.welcome();
    }

    @PutMapping("/v1/admin/mail/templates/welcome")
    public AdminMailService.WelcomeTemplate saveWelcome(@RequestParam String subject, @RequestParam String body,
            @RequestParam boolean enabled, @RequestPart(name = "image", required = false) MultipartFile image,
            @RequestParam(defaultValue = "false") boolean removeImage) {
        return service.saveWelcome(subject, body, enabled, image, removeImage);
    }
}
