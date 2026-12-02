package com.qstory.backend.storyreport.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.org.dto.ClassStudentResponse;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.org.service.ClassService;
import com.qstory.backend.storyreport.entity.StoryCompletion;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.TutorStudentStatus;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import com.qstory.backend.tutor.service.TutorStudentService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PrintedReportLinkServiceTest {
    private final StoryCompletionRepository reports = mock(StoryCompletionRepository.class);
    private final StoryCompletionService access = mock(StoryCompletionService.class);
    private final TutorStudentRepository students = mock(TutorStudentRepository.class);
    private final TutorStudentService enrollment = mock(TutorStudentService.class);
    private final ClassService classes = mock(ClassService.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PrintedReportLinkService service = new PrintedReportLinkService(reports, access, students, enrollment, classes, users);
    private final AppUser parent = AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).build();
    private final AppUser teacher = AppUser.builder().id(UUID.randomUUID()).role(Role.TUTOR).build();
    private final CurrentUser caller = new CurrentUser(parent.getId(), Role.PARENT, null);
    private final CurrentUser tutor = new CurrentUser(teacher.getId(), Role.TUTOR, null);
    private final ClassGroup group = ClassGroup.builder().id(UUID.randomUUID()).tutor(teacher).name("도서관 체험").build();
    private TutorStudent student;
    private StoryCompletion report;
    private final String token = "A".repeat(43);

    @BeforeEach
    void setup() {
        student = TutorStudent.builder().id(UUID.randomUUID()).classGroup(group).tutor(teacher).name("민서")
                .status(TutorStudentStatus.PENDING_PARENT).parentClaimCode("ABCDEFGH23").createdAt(Instant.now()).build();
        report = StoryCompletion.builder().id(UUID.randomUUID()).tutorStudent(student).user(teacher)
                .parentReportToken(token).parentReportClaimCode(student.getParentClaimCode())
                .storyId("SLEEP").completedAt(Instant.parse("2026-12-02T10:00:00Z")).className(group.getName()).build();
        when(reports.findByParentReportToken(token)).thenReturn(Optional.of(report));
        when(reports.lockById(report.getId())).thenReturn(Optional.of(report));
        when(students.lockById(student.getId())).thenReturn(Optional.of(student));
        when(users.lockActiveById(parent.getId())).thenReturn(Optional.of(parent));
        when(classes.ensureParentClaimCode(tutor, group.getId(), student.getId()))
                .thenAnswer(inv -> ClassStudentResponse.of(student));
    }

    @Test void unlinkedPrintHasStableRandomTokenAndClaimSnapshot() {
        report.setParentReportToken(null);
        var issued = service.issue(tutor, report.getId());
        assertTrue(issued.token().matches("[A-Za-z0-9_-]{43}"));
        assertEquals("민서", issued.childName());
        assertEquals(student.getParentClaimCode(), report.getParentReportClaimCode());
        assertEquals(issued.token(), service.issue(tutor, report.getId()).token());
        verify(access, times(2)).requireAccessibleCompletion(tutor, report.getId());
    }

    @Test void alreadyLinkedStudentAlsoGetsQrWithoutIssuingAnotherClaim() {
        student.setLinkedParentUser(parent);
        student.setParentClaimCode(null);
        report.setParentReportToken(null);
        assertNotNull(service.issue(tutor, report.getId()).token());
        verifyNoInteractions(classes);
    }

    @Test void onlyAuthorizedTeacherOrDirectorCanIssue() {
        assertEquals(403, assertThrows(ApiException.class, () -> service.issue(caller, report.getId())).statusCode());
        doThrow(ApiException.contractError(com.qstory.backend.common.error.ErrorCode.NOT_FOUND, "missing", 404))
                .when(access).requireAccessibleCompletion(tutor, report.getId());
        assertThrows(ApiException.class, () -> service.issue(tutor, report.getId()));
        verifyNoInteractions(classes);
    }

    @Test void groupReportCannotBecomeAnIndividualClaim() {
        report.setGroupSession(true);
        assertEquals(404, assertThrows(ApiException.class, () -> service.issue(tutor, report.getId())).statusCode());
    }

    @Test void pendingPreviewContainsOnlyConfirmationFieldsAndExactSession() {
        var preview = service.preview(caller, token);
        assertEquals(report.getId(), preview.completionId());
        assertEquals("민서", preview.studentName());
        assertFalse(preview.linked());
        verifyNoInteractions(access, enrollment);
    }

    @Test void nonParentAndMalformedTokenAreRejected() {
        assertEquals(403, assertThrows(ApiException.class, () -> service.preview(tutor, token)).statusCode());
        assertEquals(404, assertThrows(ApiException.class, () -> service.preview(caller, "bad")).statusCode());
        verifyNoInteractions(reports);
    }

    @Test void firstClaimUsesExistingEnrollmentAndRepeatedScanDoesNotEnrollAgain() {
        UUID childId = UUID.randomUUID();
        when(enrollment.enrollParentInClass(parent, group, null, null, childId, null, "ABCDEFGH23"))
                .thenAnswer(inv -> {
                    student.setLinkedParentUser(parent);
                    student.setParentClaimCode(null);
                    return student;
                });
        var input = new PrintedReportLinkService.Claim(childId, null, null);
        assertEquals(report.getId(), service.claim(caller, token, input).completionId());
        assertTrue(service.preview(caller, token).linked());
        assertTrue(service.claim(caller, token, input).linked());
        verify(enrollment, times(1)).enrollParentInClass(parent, group, null, null, childId, null, "ABCDEFGH23");
        verify(access, times(3)).requireAccessibleCompletion(caller, report.getId());
    }

    @Test void newChildCanBeCreatedThroughTheSameAtomicEnrollment() {
        service.claim(caller, token, new PrintedReportLinkService.Claim(null, "민서", 2020));
        verify(enrollment).enrollParentInClass(parent, group, "민서", 2020, null, null, "ABCDEFGH23");
    }

    @Test void otherParentCannotReadPreviewOrStealClaim() {
        student.setLinkedParentUser(AppUser.builder().id(UUID.randomUUID()).build());
        assertEquals(409, assertThrows(ApiException.class, () -> service.preview(caller, token)).statusCode());
        assertEquals(409, assertThrows(ApiException.class, () -> service.claim(caller, token, null)).statusCode());
        verifyNoInteractions(enrollment);
    }

    @Test void consumedOrReissuedClaimCannotRelinkAfterUnlinking() {
        student.setParentClaimCode(null);
        assertEquals(404, assertThrows(ApiException.class, () -> service.claim(caller, token, null)).statusCode());
        student.setParentClaimCode("NEWCODE234");
        assertEquals(404, assertThrows(ApiException.class, () -> service.preview(caller, token)).statusCode());
        assertNotEquals(token, service.issue(tutor, report.getId()).token());
    }

    @Test void archivedOrDeletedUnlinkedStudentCannotBeClaimed() {
        group.setArchivedAt(Instant.now());
        assertThrows(ApiException.class, () -> service.preview(caller, token));
        group.setArchivedAt(null);
        student.setDeletedAt(Instant.now());
        assertThrows(ApiException.class, () -> service.claim(caller, token, null));
        verifyNoInteractions(enrollment);
    }

    @Test void linkedQrStillChecksNormalReportPermissions() {
        student.setLinkedParentUser(parent);
        doThrow(ApiException.contractError(com.qstory.backend.common.error.ErrorCode.NOT_FOUND, "missing", 404))
                .when(access).requireAccessibleCompletion(caller, report.getId());
        assertThrows(ApiException.class, () -> service.preview(caller, token));
    }
}
