package com.qstory.backend.adminmail;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
     * 미리보기·시험 메일의 판: eventId(+phase)를 주면 그 이벤트 단계, 없으면 marketing(true면 지금 동의자가 받을 판, false면 기본판).
     * 예전 화면이 보내던 variant 같은 모르는 칸은 무시한다.
     */
    public record WelcomeRequest(Map<String, Object> content, boolean enabled, boolean marketing, UUID eventId, Integer phase) {}

    @PutMapping("/v1/admin/mail/templates/welcome")
    public AdminMailService.WelcomeTemplate saveWelcome(@RequestBody WelcomeRequest request) {
        return service.saveWelcome(request.content(), request.enabled());
    }

    @PostMapping("/v1/admin/mail/templates/welcome/preview")
    public AdminMailService.WelcomePreview previewWelcome(@RequestBody WelcomeRequest request) {
        return service.previewWelcome(request.content(), request.eventId(), request.phase(), request.marketing());
    }

    /** target: ME(기본)면 내 주소, TEAM이면 서버에 정해 둔 팀 메일 주소로 보낸다. */
    public record WelcomeTestRequest(Map<String, Object> content, boolean marketing, TestTarget target, UUID eventId, Integer phase) {}

    @PostMapping("/v1/admin/mail/templates/welcome/test")
    public AdminMailService.TestResult testWelcome(@RequestBody WelcomeTestRequest request) {
        return service.sendWelcomeTest(request.content(), request.eventId(), request.phase(), request.marketing(), request.target());
    }

    /** 메일 본문에 넣을 사진 목록(최근 것부터). */
    @GetMapping("/v1/admin/mail/photos")
    public List<MailImageRepository.Info> photos() {
        return service.photos();
    }

    /** 사진 올리기. 돌려준 key를 본문에 [사진:key]로 쓰거나 가입 안내 메일 사진 자리에 고른다. */
    @PostMapping("/v1/admin/mail/photos")
    public MailImageRepository.Info uploadPhoto(@RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String name) {
        return service.uploadPhoto(file, name);
    }

    /** 관리자 화면에서 사진을 보여 줄 파일. 사진은 바뀌지 않아서 브라우저가 오래 들고 있어도 된다. */
    @GetMapping("/v1/admin/mail/photos/{key}")
    public ResponseEntity<byte[]> photo(@PathVariable String key) {
        AdminMailSender.Image file = service.photoFile(key);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePrivate())
                .body(file.bytes());
    }

    /** 메일 이벤트(예: Winter 1기). 시작이 늦은 것부터. */
    @GetMapping("/v1/admin/mail/events")
    public List<MailEvent> events() {
        return service.events();
    }

    @PostMapping("/v1/admin/mail/events")
    public MailEvent createEvent(@RequestBody AdminMailService.EventInput request) {
        return service.createEvent(request);
    }

    @PutMapping("/v1/admin/mail/events/{id}")
    public MailEvent updateEvent(@PathVariable UUID id, @RequestBody AdminMailService.EventInput request) {
        return service.updateEvent(id, request);
    }

    public record EnabledRequest(boolean enabled) {}

    @PutMapping("/v1/admin/mail/events/{id}/enabled")
    public MailEvent setEventEnabled(@PathVariable UUID id, @RequestBody EnabledRequest request) {
        return service.setEventEnabled(id, request.enabled());
    }
}
