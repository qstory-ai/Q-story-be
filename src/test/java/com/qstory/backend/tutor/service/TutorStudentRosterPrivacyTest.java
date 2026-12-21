package com.qstory.backend.tutor.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.org.dto.ClassRosterEntryResponse;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.org.service.StudentClassHistoryService;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.lesson.repository.LessonRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 출석표(GET /v1/classes/by-code/{code}/roster)는 반 코드만 있으면 로그인 없이 열린다. 그래서 실명을 가리고, 이름만 적어서
 * 보호자 번호가 걸린 학생에 이어지는 길도 막는다(2026-12-22).
 */
class TutorStudentRosterPrivacyTest {

    private final TutorStudentRepository students = mock(TutorStudentRepository.class);
    private final ChildRepository children = mock(ChildRepository.class);
    private final TutorStudentService service = new TutorStudentService(
            students, mock(AppUserRepository.class), mock(NotificationPublisher.class), children,
            mock(LessonRepository.class), mock(StudentClassHistoryService.class));

    private final AppUser tutor = AppUser.builder().id(UUID.randomUUID()).role(Role.TUTOR).displayName("햇살반 선생님").build();
    private final AppUser parent = AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).displayName("보호자").build();
    private final ClassGroup sunny = ClassGroup.builder().id(UUID.randomUUID()).name("햇살반").tutor(tutor).build();

    @BeforeEach
    void setUp() {
        when(students.saveAndFlush(any(TutorStudent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(children.save(any(Child.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void 출석표_이름은_가운데를_가린다() {
        assertThat(ClassRosterEntryResponse.maskName("이아름")).isEqualTo("이*름");
        assertThat(ClassRosterEntryResponse.maskName("남궁하늘")).isEqualTo("남**늘");
        assertThat(ClassRosterEntryResponse.maskName("아름")).isEqualTo("아*");
        assertThat(ClassRosterEntryResponse.maskName("별")).isEqualTo("별");
        assertThat(ClassRosterEntryResponse.maskName(" 이 아름 ")).isEqualTo("이*름");
        // 프론트가 한 번 더 가려도 모양이 같다.
        assertThat(ClassRosterEntryResponse.maskName("이*름")).isEqualTo("이*름");

        TutorStudent student = TutorStudent.builder().id(UUID.randomUUID()).name("이아름").build();
        assertThat(ClassRosterEntryResponse.of(student, 1).name()).isEqualTo("이*름");
    }

    @Test
    void 번호가_걸린_학생은_이름만_적어서_이을_수_없다() {
        TutorStudent guarded = TutorStudent.builder().id(UUID.randomUUID()).name("이아름").classGroup(sunny)
                .guardianPhoneLast4("1234").createdAt(Instant.now()).build();
        when(students.findByClassGroup_IdAndLinkedParentUserIsNullAndDeletedAtIsNull(sunny.getId()))
                .thenReturn(List.of(guarded));

        assertThatThrownBy(() -> service.enrollParentInClass(parent, sunny, "이아름", 2020, null, null, null))
                .isInstanceOfSatisfying(ApiException.class,
                        error -> assertThat(error.code()).isEqualTo(ErrorCode.PHONE_LAST4_REQUIRED));
        assertThat(guarded.getLinkedParentUser()).isNull();
    }

    @Test
    void 번호가_없는_학생은_예전처럼_이름으로_잇는다() {
        TutorStudent open = TutorStudent.builder().id(UUID.randomUUID()).name("이아름").classGroup(sunny)
                .createdAt(Instant.now()).build();
        when(students.findByClassGroup_IdAndLinkedParentUserIsNullAndDeletedAtIsNull(sunny.getId()))
                .thenReturn(List.of(open));
        when(students.lockById(open.getId())).thenReturn(Optional.of(open));

        TutorStudent linked = service.enrollParentInClass(parent, sunny, "이아름", 2020, null, null, null);

        assertThat(linked).isSameAs(open);
        assertThat(linked.getLinkedParentUser()).isEqualTo(parent);
    }

    @Test
    void 자리를_고르고_새_프로필을_만들면_가린_이름_대신_실명을_쓴다() {
        TutorStudent seat = TutorStudent.builder().id(UUID.randomUUID()).name("이아름").classGroup(sunny)
                .createdAt(Instant.now()).build();
        when(students.lockById(seat.getId())).thenReturn(Optional.of(seat));

        TutorStudent linked = service.enrollParentInClass(parent, sunny, "이*름", 2020, null, seat.getId(), null);

        assertThat(linked).isSameAs(seat);
        assertThat(linked.getChild().getName()).isEqualTo("이아름");
    }
}
