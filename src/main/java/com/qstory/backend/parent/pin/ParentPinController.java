package com.qstory.backend.parent.pin;

import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Parent PIN", description = "부모 리포트를 열기 전에 묻는 계정 비밀번호(숫자 6자리)")
@RestController
@RequestMapping("/v1/me/parent-pin")
public class ParentPinController {

    public record SetPinRequest(String pin, String currentPin) {}
    public record VerifyPinRequest(String pin) {}
    public record ClearPinRequest(String password) {}

    private final ParentPinService service;
    private final CurrentUserResolver currentUserResolver;

    public ParentPinController(ParentPinService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "부모 비밀번호를 정했는지", description = "로그인한 누구나. {\"set\": boolean}만 돌려준다.")
    @GetMapping
    public Map<String, Object> status() {
        return service.status(currentUserResolver.require());
    }

    @Operation(summary = "부모 비밀번호 정하기·바꾸기", description = "이미 있으면 currentPin이 맞아야 한다. 틀리면 실패로 센다.")
    @PutMapping
    public Map<String, Object> set(@RequestBody SetPinRequest request) {
        return service.set(currentUserResolver.require(), request.pin(), request.currentPin());
    }

    @Operation(summary = "부모 비밀번호 확인", description = "다섯 번 틀리면 5분 동안 429 RATE_LIMITED.")
    @PostMapping("/verify")
    public Map<String, Object> verify(@RequestBody VerifyPinRequest request) {
        return service.verify(currentUserResolver.require(), request.pin());
    }

    @Operation(summary = "부모 비밀번호 지우기(잊었을 때)", description = "계정 비밀번호를 확인한다. 소셜 로그인만 쓰면 10분 안에 로그인한 토큰이어야 한다.")
    @DeleteMapping
    public Map<String, Object> clear(@RequestBody(required = false) ClearPinRequest request) {
        return service.clear(currentUserResolver.require(), request == null ? null : request.password());
    }
}
