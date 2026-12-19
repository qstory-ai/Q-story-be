package com.qstory.backend.adminmail;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
            @RequestParam(required = false) TestTarget target,
            @RequestPart(name = "image", required = false) MultipartFile image) {
        return service.sendTest(subject, body, audience, image, target);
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

    @GetMapping("/v1/admin/mail/saved-templates")
    public List<AdminMailRepository.SavedTemplate> savedTemplates() {
        return service.savedTemplates();
    }

    public record SaveTemplateRequest(String name, MailAudience audience, String subject, String body) {}

    /** 같은 이름이 있으면 덮어쓴다. 저장 뒤 목록 전체를 돌려준다. */
    @PostMapping("/v1/admin/mail/saved-templates")
    public List<AdminMailRepository.SavedTemplate> saveTemplate(@RequestBody SaveTemplateRequest request) {
        return service.saveTemplate(request.name(), request.audience(), request.subject(), request.body());
    }

    @DeleteMapping("/v1/admin/mail/saved-templates/{id}")
    public List<AdminMailRepository.SavedTemplate> deleteTemplate(@PathVariable UUID id) {
        return service.deleteTemplate(id);
    }

    @GetMapping("/v1/admin/mail/templates/welcome")
    public AdminMailService.WelcomeTemplate welcome() {
        return service.welcome();
    }

    /**
     * content: WelcomeContent 칸 이름 → 값. 빠진 칸은 시안 기본 문구로 채운다.
     * variant: 미리보기·시험 메일에서 볼 판(BEFORE_PRESALE, PRESALE_OPEN, BASIC). 없으면 marketing으로 고른다(예전 화면 호환).
     */
    public record WelcomeRequest(Map<String, Object> content, boolean enabled, boolean marketing, WelcomeVariant variant) {}

    @PutMapping("/v1/admin/mail/templates/welcome")
    public AdminMailService.WelcomeTemplate saveWelcome(@RequestBody WelcomeRequest request) {
        return service.saveWelcome(request.content(), request.enabled());
    }

    @PostMapping("/v1/admin/mail/templates/welcome/preview")
    public AdminMailService.WelcomePreview previewWelcome(@RequestBody WelcomeRequest request) {
        return service.previewWelcome(request.content(), request.variant(), request.marketing());
    }

    /** target: ME(기본)면 내 주소, TEAM이면 서버에 정해 둔 팀 메일 주소로 보낸다. */
    public record WelcomeTestRequest(Map<String, Object> content, boolean marketing, TestTarget target, WelcomeVariant variant) {}

    @PostMapping("/v1/admin/mail/templates/welcome/test")
    public AdminMailService.TestResult testWelcome(@RequestBody WelcomeTestRequest request) {
        return service.sendWelcomeTest(request.content(), request.variant(), request.marketing(), request.target());
    }
}
