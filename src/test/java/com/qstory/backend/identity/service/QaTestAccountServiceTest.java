package com.qstory.backend.identity.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.dto.AuthResponse;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.org.repository.OrganizationRepository;
import com.qstory.backend.org.tutor.service.OrganizationTutorService;
import com.qstory.backend.winterorder.WinterOrderService;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

class QaTestAccountServiceTest {
    private final QaAccessService qaAccess = mock(QaAccessService.class);
    private final AuthService auth = mock(AuthService.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final OrganizationRepository organizations = mock(OrganizationRepository.class);
    private final OrganizationTutorService organizationTutors = mock(OrganizationTutorService.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final WinterOrderService winterOrders = mock(WinterOrderService.class);
    private final QaTestAccountService service =
            new QaTestAccountService(qaAccess, auth, users, organizations, organizationTutors, encoder, tx, winterOrders);
    private final Map<String, AppUser> stored = new HashMap<>();

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        when(tx.execute(any())).thenAnswer(call -> ((TransactionCallback<Object>) call.getArgument(0)).doInTransaction(null));
        when(encoder.encode(anyString())).thenReturn("hash");
        when(users.findByLoginIdAndDeletedAtIsNull(anyString()))
                .thenAnswer(call -> Optional.ofNullable(stored.get(call.<String>getArgument(0))));
        when(users.saveOrThrowDuplicate(any(), anyString())).thenAnswer(call -> {
            AppUser user = call.getArgument(0);
            if (user.getId() == null) user.setId(UUID.randomUUID());
            stored.put(user.getLoginId(), user);
            return user;
        });
        when(users.save(any())).thenAnswer(call -> call.getArgument(0));
        when(organizations.save(any())).thenAnswer(call -> {
            Organization organization = call.getArgument(0);
            organization.setId(UUID.randomUUID());
            return organization;
        });
        when(auth.issueResponse(any(), eq(false), isNull())).thenReturn(mock(AuthResponse.class));
    }

    @Test
    void unapprovedCallerGetsNothing() {
        when(qaAccess.requireQa()).thenThrow(ApiException.contractError(
                com.qstory.backend.common.error.ErrorCode.FORBIDDEN, "no", 403));
        assertThrows(ApiException.class, () -> service.session("PARENT"));
        verifyNoInteractions(users, auth);
    }

    @Test
    void rejectsRolesOtherThanTheTestAccountKinds() {
        for (String role : new String[] {"STAFF", "QA", "nope", null}) {
            assertEquals(400, assertThrows(ApiException.class, () -> service.session(role)).statusCode());
        }
        verify(auth, never()).issueResponse(any(), anyBoolean(), any());
    }

    @Test
    void createsParentOnceAndIssuesNonRememberedSession() {
        service.session("parent");
        service.session("PARENT");
        AppUser parent = stored.get("qa-test-parent");
        assertTrue(parent.isQaTestAccount());
        assertEquals(Role.PARENT, parent.getRole());
        assertTrue(parent.getEmail().endsWith("@qstory.invalid"));
        verify(users, times(1)).saveOrThrowDuplicate(any(), anyString());
        verify(auth, times(2)).issueResponse(same(parent), eq(false), isNull());
        verifyNoInteractions(winterOrders);
    }

    @Test
    void passParentIsASecondParentWhosePassIsCheckedOnEverySession() {
        QaTestAccountService.Session first = service.session("parent_pass");
        service.session("PARENT_PASS");
        AppUser passParent = stored.get("qa-test-parent-pass");
        assertEquals("PARENT_PASS", first.role());
        assertTrue(passParent.isQaTestAccount());
        assertEquals(Role.PARENT, passParent.getRole());
        assertEquals("QA 보호자(이용권)", passParent.getDisplayName());
        assertNull(stored.get("qa-test-parent"));
        verify(winterOrders, times(2)).ensureTestPass(same(passParent));
        verify(auth, times(2)).issueResponse(same(passParent), eq(false), isNull());
    }

    @Test
    void tutorBelongsToTheDirectorsOrganization() {
        service.session("TUTOR");
        AppUser director = stored.get("qa-test-director");
        AppUser tutor = stored.get("qa-test-tutor");
        assertNotNull(director.getOrganization());
        verify(organizationTutors).linkTutor(same(director.getOrganization()), same(tutor), isNull());
    }

    @Test
    void neverHandsOutARealCustomerWhoTookTheLoginId() {
        stored.put("qa-test-parent", AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).loginId("qa-test-parent").build());
        assertThrows(ApiException.class, () -> service.session("PARENT"));
        verify(auth, never()).issueResponse(any(), anyBoolean(), any());
    }

    @Test
    void guardBlocksOnlyTestAccounts() {
        QaTestAccountService.requireNotTestAccount(AppUser.builder().build(), "x");
        assertEquals(403, assertThrows(ApiException.class, () ->
                QaTestAccountService.requireNotTestAccount(AppUser.builder().qaTestAccount(true).build(), "x")).statusCode());
    }
}
