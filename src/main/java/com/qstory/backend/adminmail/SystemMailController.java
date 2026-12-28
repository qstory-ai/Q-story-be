package com.qstory.backend.adminmail;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 관리자 화면의 자동 메일 문구(가입 인증 코드, 비밀번호 재설정, 기사 도착). 권한은 서비스에서 확인한다. */
@RestController
public class SystemMailController {

    private final SystemMailAdminService service;

    public SystemMailController(SystemMailAdminService service) {
        this.service = service;
    }

    /** HTML 메일이면 slots(칸 이름 → 문구)를 쓰고 body는 무시한다. 글자 메일이면 body를 쓴다. */
    public record SaveRequest(String subject, String body, Map<String, String> slots) {}

    public record TestRequest(String subject, String body, Map<String, String> slots, TestTarget target) {}

    @GetMapping("/v1/admin/mail/system-templates")
    public List<SystemMailAdminService.Item> list() {
        return service.list();
    }

    @PutMapping("/v1/admin/mail/system-templates/{key}")
    public SystemMailAdminService.Item save(@PathVariable String key, @RequestBody SaveRequest request) {
        return service.save(key, request.subject(), request.body(), request.slots());
    }

    /** 저장한 문구를 지우고 기본 문구로 되돌린다. */
    @DeleteMapping("/v1/admin/mail/system-templates/{key}")
    public SystemMailAdminService.Item reset(@PathVariable String key) {
        return service.reset(key);
    }

    /** target: ME(기본)면 내 주소, TEAM이면 팀 메일 주소. */
    @PostMapping("/v1/admin/mail/system-templates/{key}/test")
    public AdminMailService.TestResult test(@PathVariable String key, @RequestBody TestRequest request) {
        return service.sendTest(key, request.subject(), request.body(), request.slots(), request.target());
    }

    /** 저장 전 문구로 만든 미리보기(견본 값). HTML 메일이면 html에 그림까지 넣은 HTML이 온다. */
    @PostMapping("/v1/admin/mail/system-templates/{key}/preview")
    public SystemMailAdminService.Preview preview(@PathVariable String key, @RequestBody SaveRequest request) {
        return service.preview(key, request.subject(), request.body(), request.slots());
    }
}
