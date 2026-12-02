package com.qstory.backend.org.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.service.AuthService;
import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.org.dto.ClassStudentResponse;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.org.repository.ClassGroupRepository;
import com.qstory.backend.org.tutor.repository.OrganizationTutorRepository;
import com.qstory.backend.org.util.JoinCodeGenerator;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.TutorStudentStatus;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.lesson.repository.LessonRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import com.qstory.backend.tutor.service.TutorStudentService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 인쇄 리포트의 가입 QR - 보호자가 없는 반 학생의 연결 코드를 담임·원장이 받는다. */
class ClassServiceParentClaimCodeTest {

    private final ClassGroupRepository classGroups = mock(ClassGroupRepository.class);
    private final TutorStudentRepository students = mock(TutorStudentRepository.class);
    private final TutorStudentService tutorStudents = mock(TutorStudentService.class);
    private final StoryCompletionRepository reports = mock(StoryCompletionRepository.class);
    private final ClassService service = new ClassService(
            classGroups,
            students,
            mock(OrganizationTutorRepository.class),
            mock(AppUserRepository.class),
            mock(OrganizationService.class),
            mock(JoinCodeGenerator.class),
            mock(AuthService.class),
            tutorStudents,
            reports,
            mock(LessonRepository.class),
            mock(ClassHomeroomHistoryService.class),
            mock(NotificationPublisher.class),
            mock(StudentClassHistoryService.class));

    private final Organization org = Organization.builder().id(UUID.randomUUID()).name("햇살유치원").build();
    private final AppUser tutor = AppUser.builder().id(UUID.randomUUID()).role(Role.TUTOR).displayName("김선생").build();
    private final ClassGroup sunClass =
            ClassGroup.builder().id(UUID.randomUUID()).name("햇살반").organization(org).tutor(tutor).build();
    private TutorStudent student;

    @BeforeEach
    void setUp() {
        student = TutorStudent.builder().id(UUID.randomUUID()).name("민서").classGroup(sunClass).tutor(tutor)
                .status(TutorStudentStatus.PENDING_PARENT).build();
        when(classGroups.findById(sunClass.getId())).thenReturn(Optional.of(sunClass));
        when(students.lockById(student.getId())).thenReturn(Optional.of(student));
        when(tutorStudents.ensureParentClaimCode(student)).thenAnswer(inv -> {
            student.setParentClaimCode("ABCDEFGH23");
            return student;
        });
    }

    @Test
    void homeroomTutorGetsCode() {
        ClassStudentResponse res = service.ensureParentClaimCode(
                new CurrentUser(tutor.getId(), Role.TUTOR, null), sunClass.getId(), student.getId());
        assertEquals("ABCDEFGH23", res.parentClaimCode());
    }

    @Test
    void owningDirectorGetsCode() {
        ClassStudentResponse res = service.ensureParentClaimCode(
                new CurrentUser(UUID.randomUUID(), Role.DIRECTOR, org.getId()), sunClass.getId(), student.getId());
        assertEquals("ABCDEFGH23", res.parentClaimCode());
    }

    @Test
    void otherTeachersCannot() {
        assertThrows(ApiException.class, () -> service.ensureParentClaimCode(
                new CurrentUser(UUID.randomUUID(), Role.TUTOR, null), sunClass.getId(), student.getId()));
        verify(tutorStudents, never()).ensureParentClaimCode(any());
    }

    @Test
    void archivedClassCannot() {
        sunClass.setArchivedAt(Instant.now());
        assertThrows(ApiException.class, () -> service.ensureParentClaimCode(
                new CurrentUser(tutor.getId(), Role.TUTOR, null), sunClass.getId(), student.getId()));
        verify(tutorStudents, never()).ensureParentClaimCode(any());
    }

    @Test
    void linkedStudentIsConflict() {
        student.setLinkedParentUser(AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).build());
        ApiException e = assertThrows(ApiException.class, () -> service.ensureParentClaimCode(
                new CurrentUser(tutor.getId(), Role.TUTOR, null), sunClass.getId(), student.getId()));
        assertEquals(409, e.statusCode());
    }

    @Test
    void studentOfAnotherClassIsNotFound() {
        student.setClassGroup(ClassGroup.builder().id(UUID.randomUUID()).name("달님반").organization(org).build());
        ApiException e = assertThrows(ApiException.class, () -> service.ensureParentClaimCode(
                new CurrentUser(tutor.getId(), Role.TUTOR, null), sunClass.getId(), student.getId()));
        assertEquals(404, e.statusCode());
    }

    @Test
    void printExportUsesKoreanDayAndDoesNotLimitToFiftyRecords() {
        var from = Instant.parse("2026-12-01T15:00:00Z");
        var until = Instant.parse("2026-12-02T15:00:00Z");
        var records = java.util.stream.IntStream.range(0, 61)
                .mapToObj(i -> com.qstory.backend.storyreport.entity.StoryCompletion.builder()
                        .id(UUID.randomUUID()).user(tutor).tutorStudent(student).storyId("SLEEP")
                        .participants(java.util.Set.of(student)).completedAt(from.plusSeconds(i)).build()).toList();
        when(reports.findIndividualClassReportsBetween(sunClass.getId(), tutor.getId(), from, until)).thenReturn(records);
        var result = service.listPrintableReports(new CurrentUser(tutor.getId(), Role.TUTOR, null),
                sunClass.getId(), java.time.LocalDate.parse("2026-12-02"));
        assertEquals(61, result.size());
        verify(reports).findIndividualClassReportsBetween(sunClass.getId(), tutor.getId(), from, until);
    }
}
