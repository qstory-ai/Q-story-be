package com.qstory.backend.parent.child.photo;

import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Parent children", description = "Parent-owned child profiles (multi-child selector)")
@RestController
@RequestMapping("/v1/parents/me/children/{childId}/photo")
public class ChildPhotoController {

    public record PutPhotoRequest(String dataUrl) {
    }

    private final ChildPhotoService service;
    private final CurrentUserResolver currentUserResolver;

    public ChildPhotoController(ChildPhotoService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "Get the child's profile photo", description = "PARENT only. 204 when the child has no photo.")
    @GetMapping
    public ResponseEntity<Map<String, String>> get(@PathVariable UUID childId) {
        return service.get(currentUserResolver.requireRole(Role.PARENT), childId)
                .map(body -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @Operation(summary = "Set the child's profile photo",
            description = "PARENT only. JSON {dataUrl}: jpeg/png/webp data URL, 400KB at most after decoding.")
    @PutMapping
    public Map<String, Object> put(@PathVariable UUID childId, @RequestBody PutPhotoRequest request) {
        return service.put(currentUserResolver.requireRole(Role.PARENT), childId, request == null ? null : request.dataUrl());
    }

    @Operation(summary = "Delete the child's profile photo", description = "PARENT only.")
    @DeleteMapping
    public ResponseEntity<Void> delete(@PathVariable UUID childId) {
        service.delete(currentUserResolver.requireRole(Role.PARENT), childId);
        return ResponseEntity.noContent().build();
    }
}
