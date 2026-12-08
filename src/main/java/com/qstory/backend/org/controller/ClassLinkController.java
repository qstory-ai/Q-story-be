package com.qstory.backend.org.controller;

import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.org.classlink.ClassLinkDtos.ClassLinkRequestResponse;
import com.qstory.backend.org.classlink.ClassLinkDtos.CreateClassLinkRequest;
import com.qstory.backend.org.classlink.ClassLinkDtos.ParentClassLinkRequestResponse;
import com.qstory.backend.org.service.ClassLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Class link requests", description = "보호자가 출석표의 아이와 이어 달라고 담임에게 요청하고 담임·원장이 수락·거절한다")
@RestController
public class ClassLinkController {

    private final ClassLinkService service;
    private final CurrentUserResolver currentUserResolver;

    public ClassLinkController(ClassLinkService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "Ask the homeroom to link a roster student",
            description = "PARENT only. Body {classCode, rosterStudentId, childId | childName+childBirthYear}. Returns the "
                    + "existing PENDING request for the same student if there is one. The homeroom TUTOR (or the DIRECTOR "
                    + "when the class has none) is notified.")
    @PostMapping("/v1/classes/link-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public ParentClassLinkRequestResponse create(@RequestBody CreateClassLinkRequest request) {
        return service.request(currentUserResolver.requireRole(Role.PARENT), request);
    }

    @Operation(summary = "List pending link requests of a class",
            description = "Owning DIRECTOR or current homeroom TUTOR. Oldest first.")
    @GetMapping("/v1/classes/{classId}/link-requests")
    public List<ClassLinkRequestResponse> listPending(@PathVariable UUID classId) {
        return service.listPending(currentUserResolver.requireRole(Role.DIRECTOR, Role.TUTOR), classId);
    }

    @Operation(summary = "Accept a link request",
            description = "Owning DIRECTOR or current homeroom TUTOR. Links the parent to the student the same way a "
                    + "roster pick does and notifies the parent. 409 if already decided.")
    @PostMapping("/v1/classes/{classId}/link-requests/{requestId}/accept")
    public ClassLinkRequestResponse accept(@PathVariable UUID classId, @PathVariable UUID requestId) {
        return service.accept(currentUserResolver.requireRole(Role.DIRECTOR, Role.TUTOR), classId, requestId);
    }

    @Operation(summary = "Reject a link request",
            description = "Owning DIRECTOR or current homeroom TUTOR. Closes the request and notifies the parent.")
    @PostMapping("/v1/classes/{classId}/link-requests/{requestId}/reject")
    public ClassLinkRequestResponse reject(@PathVariable UUID classId, @PathVariable UUID requestId) {
        return service.reject(currentUserResolver.requireRole(Role.DIRECTOR, Role.TUTOR), classId, requestId);
    }
}
