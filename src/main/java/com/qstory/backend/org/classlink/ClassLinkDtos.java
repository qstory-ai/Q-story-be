package com.qstory.backend.org.classlink;

import java.time.Instant;
import java.util.UUID;

/** 보호자 연결 요청 API의 요청·응답 모양(149). */
public final class ClassLinkDtos {

    private ClassLinkDtos() {}

    /** 보호자가 보내는 요청 - 반 코드와 출석표에서 고른 학생, 그리고 올릴 아이(이미 등록한 아이 또는 이름·출생연도). */
    public record CreateClassLinkRequest(
            String classCode, UUID rosterStudentId, UUID childId, String childName, Integer childBirthYear) {}

    /** 보호자가 받는 응답 - 요청이 어느 반의 어느 학생에 대한 것인지. */
    public record ParentClassLinkRequestResponse(
            UUID id, String status, String className, UUID studentId, Instant createdAt) {

        public static ParentClassLinkRequestResponse of(ClassLinkRequest request) {
            return new ParentClassLinkRequestResponse(
                    request.getId(), request.getStatus().name(), request.getClassGroup().getName(),
                    request.getTutorStudent().getId(), request.getCreatedAt());
        }
    }

    /** 담임·원장이 보는 요청 - 명단의 학생 이름과 요청한 보호자 이름, 보호자가 적은 아이 이름. */
    public record ClassLinkRequestResponse(
            UUID id, UUID studentId, String studentName, String parentDisplayName, String childName,
            String status, Instant createdAt, Instant decidedAt) {

        public static ClassLinkRequestResponse of(ClassLinkRequest request) {
            String childName = request.getChild() != null ? request.getChild().getName() : request.getChildName();
            return new ClassLinkRequestResponse(
                    request.getId(), request.getTutorStudent().getId(), request.getTutorStudent().getName(),
                    request.getParentUser().getDisplayName(), childName, request.getStatus().name(),
                    request.getCreatedAt(), request.getDecidedAt());
        }
    }
}
