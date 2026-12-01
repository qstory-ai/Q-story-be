package com.qstory.backend.org.guardiancontact;

import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.org.guardiancontact.TrialGuardianContactDtos.Item;
import com.qstory.backend.org.guardiancontact.TrialGuardianContactDtos.MarkSentRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 체험 모드 보호자 문자 연락처(113). 보호자 휴대폰 번호라 내부 운영 역할(Role.STAFF)만 읽는다. */
@Tag(name = "Trial guardian contacts (internal)", description = "STAFF-only list of guardian phones from kiosk events")
@RestController
public class TrialGuardianContactAdminController {

    private final TrialGuardianContactService service;
    private final CurrentUserResolver currentUserResolver;

    public TrialGuardianContactAdminController(
            TrialGuardianContactService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "List guardian contacts from kiosk events",
            description = "STAFF only. Last 30 days, newest first. joinCode + claimCode build the guardian link "
                    + "(the same one as the tablet's done-screen QR). claimCode is null once a guardian has linked.")
    @GetMapping("/v1/admin/trial-guardian-contacts")
    public List<Item> list() {
        currentUserResolver.requireRole(Role.STAFF);
        return service.listRecent();
    }

    @Operation(summary = "Mark guardian contacts as texted",
            description = "STAFF only. sent=false clears the mark. At most 500 ids.")
    @PostMapping("/v1/admin/trial-guardian-contacts/sent")
    public Map<String, Integer> markSent(@RequestBody MarkSentRequest request) {
        currentUserResolver.requireRole(Role.STAFF);
        return Map.of("updated", service.markSent(request.ids(), request.sent()));
    }
}
