package com.qstory.backend.org.guardiancontact;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.org.dto.AddClassStudentRequest;
import com.qstory.backend.org.dto.ClassStudentResponse;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.org.guardiancontact.TrialGuardianContactDtos.Item;
import com.qstory.backend.org.service.ClassService;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 체험 모드 현장 등록 때 받는 보호자 문자 연락처(113). */
class TrialGuardianContactServiceTest {

    private final ClassService classService = mock(ClassService.class);
    private final TutorStudentRepository students = mock(TutorStudentRepository.class);
    private final TrialGuardianContactRepository contacts = mock(TrialGuardianContactRepository.class);
    private final TrialGuardianContactService service = new TrialGuardianContactService(classService, students, contacts);

    private final CurrentUser tutor = new CurrentUser(UUID.randomUUID(), Role.TUTOR, null, false, 0, Instant.now());
    private final UUID classId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();

    private ClassStudentResponse added() {
        return new ClassStudentResponse(studentId, "김하늘", "?", "PENDING_PARENT", null, null,
                Instant.now(), null, null, null, "ABC123", null);
    }

    @Test
    void nameOnlyAddsNoContact() {
        AddClassStudentRequest request = new AddClassStudentRequest("김하늘", "  ", null, null);
        when(classService.addWalkInStudent(tutor, classId, request)).thenReturn(added());

        service.addWalkInStudent(tutor, classId, request);

        verify(contacts, never()).save(any());
    }

    @Test
    void phoneIsNormalizedAndSavedWithConsent() {
        AddClassStudentRequest request = new AddClassStudentRequest("김하늘", "010-1234-5678", true, null);
        when(classService.addWalkInStudent(tutor, classId, request)).thenReturn(added());
        TutorStudent ref = TutorStudent.builder().id(studentId).build();
        when(students.getReferenceById(studentId)).thenReturn(ref);

        service.addWalkInStudent(tutor, classId, request);

        ArgumentCaptor<TrialGuardianContact> saved = ArgumentCaptor.forClass(TrialGuardianContact.class);
        verify(contacts).save(saved.capture());
        assertThat(saved.getValue().getPhone()).isEqualTo("01012345678");
        assertThat(saved.getValue().getStudent()).isSameAs(ref);
        assertThat(saved.getValue().getConsentedAt()).isNotNull();
        assertThat(saved.getValue().getSentAt()).isNull();
    }

    @Test
    void phoneWithoutConsentIsRejectedBeforeTheStudentIsAdded() {
        AddClassStudentRequest request = new AddClassStudentRequest("김하늘", "01012345678", false, null);

        assertThatThrownBy(() -> service.addWalkInStudent(tutor, classId, request)).isInstanceOf(ApiException.class);
        verify(classService, never()).addWalkInStudent(any(), any(), any());
    }

    @Test
    void badPhoneIsRejectedBeforeTheStudentIsAdded() {
        for (String bad : List.of("1234", "02-123-4567", "010123456789", "01512345678")) {
            AddClassStudentRequest request = new AddClassStudentRequest("김하늘", bad, true, null);
            assertThatThrownBy(() -> service.addWalkInStudent(tutor, classId, request))
                    .as(bad).isInstanceOf(ApiException.class);
        }
        verify(classService, never()).addWalkInStudent(any(), any(), any());
    }

    @Test
    void normalizeAcceptsCommonMobileShapes() {
        assertThat(TrialGuardianContactService.normalizePhone("010 1234 5678")).isEqualTo("01012345678");
        assertThat(TrialGuardianContactService.normalizePhone("011-123-4567")).isEqualTo("0111234567");
        assertThat(TrialGuardianContactService.normalizePhone(null)).isNull();
        assertThat(TrialGuardianContactService.normalizePhone("--")).isNull();
    }

    @Test
    void itemCarriesClaimCodeUntilAGuardianLinks() {
        Organization org = Organization.builder().name("송파도서관").build();
        ClassGroup group = ClassGroup.builder().name("12월 체험").joinCode("JOIN01").organization(org).build();
        TutorStudent student = TutorStudent.builder().id(studentId).name("김하늘").classGroup(group)
                .parentClaimCode("ABC123").build();
        TrialGuardianContact contact = TrialGuardianContact.builder().id(UUID.randomUUID()).student(student)
                .phone("01012345678").createdAt(Instant.now()).build();

        Item open = TrialGuardianContactService.item(contact);
        assertThat(open.claimCode()).isEqualTo("ABC123");
        assertThat(open.joinCode()).isEqualTo("JOIN01");
        assertThat(open.organizationName()).isEqualTo("송파도서관");
        assertThat(open.linked()).isFalse();

        student.setLinkedParentUser(AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).build());
        Item linked = TrialGuardianContactService.item(contact);
        assertThat(linked.claimCode()).isNull();
        assertThat(linked.linked()).isTrue();
    }

    @Test
    void markSentAndUnmark() {
        List<UUID> ids = List.of(UUID.randomUUID());
        service.markSent(ids, null);
        verify(contacts).markSent(eq(ids), any(Instant.class));
        service.markSent(ids, false);
        verify(contacts).markSent(eq(ids), isNull());
        assertThat(service.markSent(List.of(), true)).isZero();
        verify(contacts, never()).markSent(eq(List.of()), any());
    }
}
