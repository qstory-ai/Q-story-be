package com.qstory.backend.org.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.org.classlink.ClassLinkAttempt;
import com.qstory.backend.org.classlink.ClassLinkAttemptRepository;
import com.qstory.backend.org.classlink.ClassLinkDtos.CreateClassLinkRequest;
import com.qstory.backend.org.classlink.ClassLinkRequest;
import com.qstory.backend.org.classlink.ClassLinkRequest.Status;
import com.qstory.backend.org.classlink.ClassLinkRequestRepository;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import com.qstory.backend.tutor.service.TutorStudentService;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 반 연동 개편(148-149) - 출석표에서 고른 아이의 번호 뒷자리 확인과 담임에게 보내는 연결 요청. */
class ClassLinkServiceTest {

    private final ClassService classService = mock(ClassService.class);
    private final TutorStudentRepository students = mock(TutorStudentRepository.class);
    private final TutorStudentService tutorStudentService = mock(TutorStudentService.class);
    private final ClassLinkAttemptRepository attempts = mock(ClassLinkAttemptRepository.class);
    private final ClassLinkRequestRepository requests = mock(ClassLinkRequestRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final NotificationPublisher notifications = mock(NotificationPublisher.class);
    private final ClassLinkService service = new ClassLinkService(
            classService, students, tutorStudentService, attempts, requests, users, mock(ChildRepository.class),
            notifications);

    private final Organization org = Organization.builder().id(UUID.randomUUID()).name("햇살유치원").build();
    private final AppUser tutor = AppUser.builder().id(UUID.randomUUID()).role(Role.TUTOR).displayName("김선생").build();
    private final AppUser parent = AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).displayName("민서 엄마").build();
    private final ClassGroup sunClass =
            ClassGroup.builder().id(UUID.randomUUID()).name("햇살반").organization(org).tutor(tutor).build();
    private final CurrentUser parentCaller = new CurrentUser(parent.getId(), Role.PARENT, null);
    private final CurrentUser tutorCaller = new CurrentUser(tutor.getId(), Role.TUTOR, null);
    private TutorStudent student;

    @BeforeEach
    void setUp() {
        student = TutorStudent.builder().id(UUID.randomUUID()).name("김민서").classGroup(sunClass).tutor(tutor)
                .guardianPhoneLast4("1234").build();
        when(classService.resolveClassGroup("SUN123")).thenReturn(sunClass);
        when(students.findById(student.getId())).thenReturn(Optional.of(student));
        when(users.getReferenceById(parent.getId())).thenReturn(parent);
        when(users.findById(parent.getId())).thenReturn(Optional.of(parent));
        when(users.lockActiveById(parent.getId())).thenReturn(Optional.of(parent));
        when(classService.requireAccess(tutorCaller, sunClass.getId()))
                .thenReturn(new ClassService.Access(sunClass, ClassService.AccessLevel.HOMEROOM));
    }

    @Test
    void 뒷자리가_맞으면_통과하고_틀린_횟수를_남기지_않는다() {
        service.verifyRosterPick(parentCaller, "SUN123", student.getId(), "1234");
        verify(attempts, never()).save(any());
    }

    @Test
    void 하이픈이_섞여도_숫자만_비교한다() {
        service.verifyRosterPick(parentCaller, "SUN123", student.getId(), " 12-34 ");
        verify(attempts, never()).save(any());
    }

    @Test
    void 뒷자리가_없는_학생이나_명단_밖_학생은_예전처럼_통과한다() {
        student.setGuardianPhoneLast4(null);
        service.verifyRosterPick(parentCaller, "SUN123", student.getId(), null);
        service.verifyRosterPick(parentCaller, "SUN123", UUID.randomUUID(), null);
        service.verifyRosterPick(parentCaller, "SUN123", null, null);
        verify(attempts, never()).save(any());
    }

    @Test
    void 틀리면_남은_횟수를_알려_주고_횟수를_센다() {
        assertThatThrownBy(() -> service.verifyRosterPick(parentCaller, "SUN123", student.getId(), "9999"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.PHONE_LAST4_MISMATCH);
                    assertThat(e.getMessage()).contains("2번 더");
                });
        ArgumentCaptor<ClassLinkAttempt> saved = ArgumentCaptor.forClass(ClassLinkAttempt.class);
        verify(attempts).save(saved.capture());
        assertThat(saved.getValue().getFailedCount()).isEqualTo(1);
    }

    @Test
    void 세_번째로_틀리면_막는다() {
        ClassLinkAttempt previous = ClassLinkAttempt.builder().id(UUID.randomUUID()).parentUser(parent)
                .tutorStudent(student).failedCount(2).build();
        when(attempts.findByParentUser_IdAndTutorStudent_Id(parent.getId(), student.getId()))
                .thenReturn(Optional.of(previous));
        assertThatThrownBy(() -> service.verifyRosterPick(parentCaller, "SUN123", student.getId(), "0000"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.PHONE_LAST4_LOCKED));
        assertThat(previous.getFailedCount()).isEqualTo(3);
    }

    @Test
    void 막힌_뒤에는_맞는_번호도_받지_않는다() {
        ClassLinkAttempt locked = ClassLinkAttempt.builder().id(UUID.randomUUID()).parentUser(parent)
                .tutorStudent(student).failedCount(3).build();
        when(attempts.findByParentUser_IdAndTutorStudent_Id(parent.getId(), student.getId()))
                .thenReturn(Optional.of(locked));
        assertThatThrownBy(() -> service.verifyRosterPick(parentCaller, "SUN123", student.getId(), "1234"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.PHONE_LAST4_LOCKED));
    }

    @Test
    void 가입하며_뒷자리_있는_학생을_고르면_막는다() {
        assertThatThrownBy(() -> service.rejectUnverifiedSignupPick("SUN123", student.getId()))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.PHONE_LAST4_REQUIRED));
        student.setGuardianPhoneLast4(null);
        service.rejectUnverifiedSignupPick("SUN123", student.getId());
    }

    @Test
    void 연결_요청을_남기면_담임에게_알린다() {
        when(requests.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var response = service.request(parentCaller,
                new CreateClassLinkRequest("SUN123", student.getId(), null, " 민서 ", 2020));
        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(response.className()).isEqualTo("햇살반");
        verify(notifications).publish(eq(tutor.getId()), eq("class-link-requested"), anyString(), anyString(),
                eq("/tutor/classes/" + sunClass.getId()), anyString());
    }

    @Test
    void 대기_중인_요청이_있으면_새로_만들지_않는다() {
        ClassLinkRequest pending = pendingRequest();
        when(requests.findFirstByTutorStudent_IdAndParentUser_IdAndStatus(student.getId(), parent.getId(), Status.PENDING))
                .thenReturn(Optional.of(pending));
        var response = service.request(parentCaller,
                new CreateClassLinkRequest("SUN123", student.getId(), null, "민서", 2020));
        assertThat(response.id()).isEqualTo(pending.getId());
        verify(requests, never()).saveAndFlush(any());
    }

    @Test
    void 아이_이름이_없으면_요청을_받지_않는다() {
        assertThatThrownBy(() -> service.request(parentCaller,
                new CreateClassLinkRequest("SUN123", student.getId(), null, " ", null)))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void 수락하면_출석표_선택과_같은_길로_잇고_보호자에게_알린다() {
        ClassLinkRequest pending = pendingRequest();
        when(requests.findById(pending.getId())).thenReturn(Optional.of(pending));
        var response = service.accept(tutorCaller, sunClass.getId(), pending.getId());
        assertThat(response.status()).isEqualTo("ACCEPTED");
        verify(tutorStudentService).enrollParentInClass(parent, sunClass, "민서", 2020, null, student.getId());
        verify(notifications).publish(eq(parent.getId()), eq("class-link-accepted"), anyString(), anyString(),
                anyString(), anyString());
    }

    @Test
    void 거절하면_요청만_닫는다() {
        ClassLinkRequest pending = pendingRequest();
        when(requests.findById(pending.getId())).thenReturn(Optional.of(pending));
        var response = service.reject(tutorCaller, sunClass.getId(), pending.getId());
        assertThat(response.status()).isEqualTo("REJECTED");
        verify(tutorStudentService, never()).enrollParentInClass(any(), any(), any(), any(), any(), any());
    }

    @Test
    void 이미_처리한_요청은_다시_처리하지_않는다() {
        ClassLinkRequest done = pendingRequest();
        done.setStatus(Status.ACCEPTED);
        when(requests.findById(done.getId())).thenReturn(Optional.of(done));
        assertThatThrownBy(() -> service.reject(tutorCaller, sunClass.getId(), done.getId()))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.JOIN_REQUEST_ALREADY_DECIDED));
    }

    @Test
    void 지난_담임은_요청을_볼_수_없다() {
        CurrentUser former = new CurrentUser(UUID.randomUUID(), Role.TUTOR, null);
        when(classService.requireAccess(former, sunClass.getId()))
                .thenReturn(new ClassService.Access(sunClass, ClassService.AccessLevel.FORMER_HOMEROOM));
        assertThatThrownBy(() -> service.listPending(former, sunClass.getId())).isInstanceOf(ApiException.class);
    }

    @Test
    void 다른_반의_요청은_찾을_수_없다() {
        ClassGroup other = ClassGroup.builder().id(UUID.randomUUID()).name("달님반").organization(org).build();
        ClassLinkRequest elsewhere = pendingRequest();
        elsewhere.setClassGroup(other);
        when(requests.findById(elsewhere.getId())).thenReturn(Optional.of(elsewhere));
        assertThatThrownBy(() -> service.accept(tutorCaller, sunClass.getId(), elsewhere.getId()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    private ClassLinkRequest pendingRequest() {
        return ClassLinkRequest.builder().id(UUID.randomUUID()).classGroup(sunClass).tutorStudent(student)
                .parentUser(parent).childName("민서").childBirthYear(2020).status(Status.PENDING)
                .createdAt(Instant.now()).build();
    }
}
