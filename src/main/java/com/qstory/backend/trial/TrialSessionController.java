package com.qstory.backend.trial;

import com.fasterxml.jackson.databind.JsonNode;
import com.qstory.backend.identity.security.CurrentUserResolver;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/trial-sessions")
public class TrialSessionController {
    private final TrialSessionService service;
    private final TrialGuardianCodeService guardianCodes;
    private final CurrentUserResolver users;
    public TrialSessionController(TrialSessionService service, TrialGuardianCodeService guardianCodes, CurrentUserResolver users) { this.service=service; this.guardianCodes=guardianCodes; this.users=users; }
    public record Open(String token, UUID betaSessionId, String storyId) {}
    public record Checkpoint(String token, String activity, long revision, JsonNode snapshot) {}
    /** childId(선택): 체험 기록을 이 보호자의 어느 아이 기록으로 저장할지. 없으면 예전처럼 아이 없이 저장한다. */
    public record Claim(String token, UUID childId) {}
    /** 보호자 코드. 토큰처럼 주소가 아니라 본문으로만 받는다. */
    public record GuardianCode(String token, String code) {}
    @PostMapping("/{id}")
    public Map<String,Object> open(@PathVariable UUID id, @RequestBody Open input) { return service.open(id,input.token(),input.betaSessionId(),input.storyId(),users.currentOrNull()); }
    @PostMapping("/{id}/checkpoint")
    public Map<String,Object> checkpoint(@PathVariable UUID id,@RequestBody Checkpoint input) { service.checkpoint(id,input.token(),input.activity(),input.revision(),input.snapshot(),users.currentOrNull()); return Map.of("saved",true); }
    @PostMapping("/{id}/claim")
    public Map<String,Object> claim(@PathVariable UUID id,@RequestBody Claim input) { return service.claim(id,input.token(),input.childId(),users.require()); }
    @PostMapping("/{id}/guardian-code")
    public Map<String,Object> setGuardianCode(@PathVariable UUID id,@RequestBody GuardianCode input) { return guardianCodes.set(id,input.token(),input.code(),users.currentOrNull()); }
    @PostMapping("/{id}/guardian-code/status")
    public Map<String,Object> guardianCodeStatus(@PathVariable UUID id,@RequestBody Claim input) { return guardianCodes.status(id,input.token(),users.currentOrNull()); }
    @PostMapping("/{id}/guardian-code/verify")
    public Map<String,Object> verifyGuardianCode(@PathVariable UUID id,@RequestBody GuardianCode input) { return guardianCodes.verify(id,input.token(),input.code(),users.currentOrNull()); }
    @GetMapping("/for-completion/{id}")
    public List<Map<String,Object>> report(@PathVariable UUID id) { return service.forCompletion(id,users.require()); }
}
