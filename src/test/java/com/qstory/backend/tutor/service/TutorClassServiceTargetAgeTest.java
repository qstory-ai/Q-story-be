package com.qstory.backend.tutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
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
import com.qstory.backend.org.dto.ClassResponse;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.org.repository.ClassGroupRepository;
import com.qstory.backend.org.service.ClassHomeroomHistoryService;
import com.qstory.backend.org.tutor.repository.OrganizationTutorRepository;
import com.qstory.backend.org.util.JoinCodeGenerator;
import com.qstory.backend.tutor.dto.CreateTutorClassRequest;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 146: 선생님이 반을 만들 때 대상 연령을 선택으로 적고, 반 응답에 그대로 돌려준다. */
class TutorClassServiceTargetAgeTest {

    private final ClassGroupRepository classGroupRepository = mock(ClassGroupRepository.class);
    private final AppUserRepository userRepository = mock(AppUserRepository.class);
    private final JoinCodeGenerator joinCodeGenerator = mock(JoinCodeGenerator.class);
    private final TutorClassService service = new TutorClassService(
            classGroupRepository, mock(OrganizationTutorRepository.class), userRepository, joinCodeGenerator,
            mock(ClassHomeroomHistoryService.class));

    private final AppUser kim = AppUser.builder().id(UUID.randomUUID()).role(Role.TUTOR).displayName("김선생").build();
    private final CurrentUser caller = new CurrentUser(kim.getId(), Role.TUTOR, null);

    TutorClassServiceTargetAgeTest() {
        when(userRepository.getReferenceById(kim.getId())).thenReturn(kim);
        when(joinCodeGenerator.generateUniqueClassCode(classGroupRepository)).thenReturn("SUN12345");
        when(classGroupRepository.save(any(ClassGroup.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void storesTrimmedTargetAge() {
        ClassResponse created = service.create(caller, new CreateTutorClassRequest("햇살반", null, "  만 5세 "));

        assertEquals("만 5세", created.targetAge());
        assertEquals("햇살반", created.name());
    }

    @Test
    void blankOrMissingTargetAgeIsNull() {
        assertNull(service.create(caller, new CreateTutorClassRequest("햇살반", null, "   ")).targetAge());
        assertNull(service.create(caller, new CreateTutorClassRequest("햇살반", null)).targetAge());
    }

    @Test
    void rejectsTargetAgeLongerThanTwentyCharacters() {
        ApiException error = assertThrows(ApiException.class,
                () -> service.create(caller, new CreateTutorClassRequest("햇살반", null, "가".repeat(21))));

        assertEquals(ErrorCode.VALIDATION_FAILED, error.code());
        verify(classGroupRepository, never()).save(any(ClassGroup.class));
    }
}
