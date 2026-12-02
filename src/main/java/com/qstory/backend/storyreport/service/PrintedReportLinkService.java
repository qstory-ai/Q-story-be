package com.qstory.backend.storyreport.service;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.org.service.ClassService;
import com.qstory.backend.storyreport.SessionKind;
import com.qstory.backend.storyreport.entity.StoryCompletion;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import com.qstory.backend.tutor.service.TutorStudentService;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrintedReportLinkService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final StoryCompletionRepository reports;
    private final StoryCompletionService access;
    private final TutorStudentRepository students;
    private final TutorStudentService enrollment;
    private final ClassService classes;
    private final AppUserRepository users;

    public PrintedReportLinkService(StoryCompletionRepository reports, StoryCompletionService access,
            TutorStudentRepository students, TutorStudentService enrollment, ClassService classes,
            AppUserRepository users) {
        this.reports = reports;
        this.access = access;
        this.students = students;
        this.enrollment = enrollment;
        this.classes = classes;
        this.users = users;
    }

    public record IssuedLink(String token, String childName) {}
    public record Preview(UUID completionId, String studentName, String storyId, Instant completedAt,
            String className, boolean linked) {}
    public record Claim(UUID childId, String childName, Integer childBirthYear) {}

    @Transactional
    public IssuedLink issue(CurrentUser caller, UUID id) {
        if (caller.role() != Role.TUTOR && caller.role() != Role.DIRECTOR) throw forbidden();
        access.requireAccessibleCompletion(caller, id);
        StoryCompletion report = reports.lockById(id).orElseThrow(PrintedReportLinkService::missing);
        TutorStudent student = studentOf(report);
        student = students.lockById(student.getId()).orElseThrow(PrintedReportLinkService::missing);
        if (student.getDeletedAt() != null) throw missing();
        String claim = null;
        if (student.getLinkedParentUser() == null) {
            requireActiveStudent(student);
            // Checks current class ownership too: a former teacher cannot issue a new claim.
            claim = classes.ensureParentClaimCode(caller, student.getClassGroup().getId(), student.getId()).parentClaimCode();
        }
        if (report.getParentReportToken() == null
                || (student.getLinkedParentUser() == null && !Objects.equals(claim, report.getParentReportClaimCode()))) {
            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);
            report.setParentReportToken(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
            report.setParentReportClaimCode(claim);
            reports.saveAndFlush(report);
        }
        return new IssuedLink(report.getParentReportToken(), student.getName());
    }

    @Transactional(readOnly = true)
    public Preview preview(CurrentUser caller, String token) {
        requireParent(caller);
        StoryCompletion report = find(token);
        TutorStudent student = studentOf(report);
        boolean linked = check(caller, report, student);
        return preview(report, student, linked);
    }

    @Transactional
    public Preview claim(CurrentUser caller, String token, Claim input) {
        requireParent(caller);
        // Same lock ordering as normal enrollment; double submission creates only one child/link.
        var parent = users.lockActiveById(caller.userId()).orElseThrow(PrintedReportLinkService::forbidden);
        StoryCompletion report = find(token);
        TutorStudent student = students.lockById(studentOf(report).getId()).orElseThrow(PrintedReportLinkService::missing);
        if (check(caller, report, student)) return preview(report, student, true);
        if (input == null) throw ApiException.contractError(ErrorCode.CHILD_INFO_REQUIRED, "연결할 아이를 확인해 주세요.");
        enrollment.enrollParentInClass(parent, student.getClassGroup(), input.childName(), input.childBirthYear(),
                input.childId(), null, report.getParentReportClaimCode());
        // Reuse the normal permission check; knowing a token never bypasses report authorization.
        access.requireAccessibleCompletion(caller, report.getId());
        return preview(report, student, true);
    }

    private boolean check(CurrentUser caller, StoryCompletion report, TutorStudent student) {
        if (student.getDeletedAt() != null) throw missing();
        if (student.getLinkedParentUser() != null) {
            if (!student.getLinkedParentUser().getId().equals(caller.userId())) {
                throw ApiException.contractError(ErrorCode.DUPLICATE_CHILD_LINK,
                        "이미 다른 보호자 계정에 연결된 리포트예요. 연결한 계정으로 로그인해 주세요.", 409);
            }
            access.requireAccessibleCompletion(caller, report.getId());
            return true;
        }
        requireActiveStudent(student);
        if (report.getParentReportClaimCode() == null
                || !report.getParentReportClaimCode().equals(student.getParentClaimCode())) throw missing();
        return false;
    }

    private StoryCompletion find(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw missing();
        return reports.findByParentReportToken(token).orElseThrow(PrintedReportLinkService::missing);
    }

    private static TutorStudent studentOf(StoryCompletion report) {
        if (report.sessionKind() != SessionKind.TUTOR || report.getTutorStudent() == null) throw missing();
        return report.getTutorStudent();
    }

    private static void requireActiveStudent(TutorStudent student) {
        if (student.isGraduated() || student.getClassGroup() == null
                || student.getClassGroup().getArchivedAt() != null) throw missing();
    }

    private static Preview preview(StoryCompletion report, TutorStudent student, boolean linked) {
        return new Preview(report.getId(), student.getName(), report.getStoryId(), report.getCompletedAt(), report.getClassName(), linked);
    }

    private static void requireParent(CurrentUser caller) {
        if (caller.role() != Role.PARENT) throw forbidden();
    }

    private static ApiException forbidden() {
        return ApiException.contractError(ErrorCode.FORBIDDEN, "이 계정으로는 리포트를 연결할 수 없어요.", 403);
    }

    private static ApiException missing() {
        return ApiException.contractError(ErrorCode.NOT_FOUND, "사용할 수 없는 리포트 QR이에요. 운영자에게 다시 받아 주세요.", 404);
    }
}
