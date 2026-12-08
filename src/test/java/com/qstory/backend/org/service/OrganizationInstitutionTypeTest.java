package com.qstory.backend.org.service;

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
import com.qstory.backend.identity.security.JwtService;
import com.qstory.backend.identity.service.ConsentService;
import com.qstory.backend.identity.service.UserSummaryFactory;
import com.qstory.backend.institution.repository.PublicInstitutionRepository;
import com.qstory.backend.org.dto.CreateOrganizationRequest;
import com.qstory.backend.org.dto.OrganizationProfileResponse;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.org.repository.OrganizationRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 147: 기관 등록 때 기관 유형을 선택으로 적고, 원장의 기관 정보에 그대로 돌려준다. */
class OrganizationInstitutionTypeTest {

    private final OrganizationRepository organizationRepository = mock(OrganizationRepository.class);
    private final AppUserRepository userRepository = mock(AppUserRepository.class);
    private final OrganizationService service = new OrganizationService(
            organizationRepository, userRepository, mock(JwtService.class), mock(UserSummaryFactory.class),
            mock(PublicInstitutionRepository.class), mock(ConsentService.class));

    private static final String ACK = "2026-10-v2";

    private final AppUser director = AppUser.builder().id(UUID.randomUUID()).role(Role.DIRECTOR).build();
    private final CurrentUser caller = new CurrentUser(director.getId(), Role.DIRECTOR, null);

    @BeforeEach
    void setUp() {
        when(userRepository.findById(director.getId())).thenReturn(Optional.of(director));
        when(userRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(organizationRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            Organization organization = invocation.getArgument(0);
            if (organization.getId() == null) organization.setId(UUID.randomUUID());
            return organization;
        });
    }

    @Test
    void storesTrimmedInstitutionType() {
        service.create(caller, new CreateOrganizationRequest("별빛 공부방", true, ACK, null, "  학원 "));

        assertEquals("학원", saved().getInstitutionType());
    }

    @Test
    void blankOrMissingInstitutionTypeIsNull() {
        service.create(caller, new CreateOrganizationRequest("별빛 공부방", true, ACK, null, " "));

        assertNull(saved().getInstitutionType());
    }

    @Test
    void rejectsInstitutionTypeLongerThanFortyCharacters() {
        ApiException error = assertThrows(ApiException.class, () -> service.create(
                caller, new CreateOrganizationRequest("별빛 공부방", true, ACK, null, "가".repeat(41))));

        assertEquals(ErrorCode.VALIDATION_FAILED, error.code());
        verify(organizationRepository, never()).saveAndFlush(any());
    }

    @Test
    void profileCarriesInstitutionType() {
        Organization organization = Organization.builder()
                .id(UUID.randomUUID()).name("별빛 공부방").institutionType("학원").build();

        OrganizationProfileResponse profile = OrganizationProfileResponse.of(organization, null);

        assertEquals("학원", profile.institutionType());
        assertNull(profile.publicInstitution());
    }

    private Organization saved() {
        ArgumentCaptor<Organization> captor = ArgumentCaptor.forClass(Organization.class);
        verify(organizationRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }
}
