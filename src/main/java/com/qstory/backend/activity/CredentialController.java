package com.qstory.backend.activity;

import com.qstory.backend.identity.security.CurrentUserResolver;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;

/**
 * 받은 자격증 목록(서재 자격증 모음, db/schema/110).
 * GET /v1/credentials?childId= 또는 ?tutorStudentId=. 로그인한 사용자가 그 아이(학생) 몫으로 받은 것만 준다.
 * 남의 아이 id를 넣어도 부른 사용자 조건으로 거르므로 빈 목록이 된다.
 */
@RestController
@RequestMapping("/v1/credentials")
public class CredentialController {
    private final CredentialService credentials;
    private final CurrentUserResolver users;

    public CredentialController(CredentialService credentials, CurrentUserResolver users) {
        this.credentials = credentials; this.users = users;
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) UUID childId, @RequestParam(required = false) UUID tutorStudentId) {
        List<Map<String, Object>> items = credentials.list(users.require(), childId, tutorStudentId);
        return Map.of("credentials", items);
    }
}
