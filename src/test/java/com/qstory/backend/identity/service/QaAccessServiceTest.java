package com.qstory.backend.identity.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.QaAccessStatus;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.identity.security.TokenVersionCheck;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class QaAccessServiceTest {
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final CurrentUserResolver current = mock(CurrentUserResolver.class);
    private final TokenVersionCheck tokens = mock(TokenVersionCheck.class);
    private final QaAccessService service = new QaAccessService(users, current, tokens);

    private AppUser caller(Role role, QaAccessStatus status, boolean manager) {
        AppUser user = AppUser.builder().id(UUID.randomUUID()).role(role).qaAccessStatus(status).qaAccountManager(manager).build();
        // Even a stale STAFF claim must not grant management if the DB no longer says so.
        when(current.require()).thenReturn(new CurrentUser(user.getId(), Role.STAFF, null));
        when(users.findByIdAndDeletedAtIsNull(user.getId())).thenReturn(Optional.of(user));
        when(users.lockActiveById(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    private AppUser target(QaAccessStatus status) {
        AppUser user = AppUser.builder().id(UUID.randomUUID()).role(Role.QA).qaAccessStatus(status).tokenVersion(3).build();
        when(users.lockActiveById(user.getId())).thenReturn(Optional.of(user));
        when(users.save(any())).thenAnswer(call -> call.getArgument(0));
        return user;
    }

    @ParameterizedTest
    @EnumSource(QaAccessStatus.class)
    void ordinaryQaUsersCannotListOrApproveAccounts(QaAccessStatus status) {
        caller(Role.QA, status, false);
        assertEquals(status == QaAccessStatus.APPROVED, service.access().canUseQa());
        if (status == QaAccessStatus.APPROVED) assertNotNull(service.requireQa());
        else assertEquals(403, assertThrows(ApiException.class, service::requireQa).statusCode());
        assertFalse(service.access().canManageAccounts());
        assertEquals(403, assertThrows(ApiException.class, () -> service.accounts(0)).statusCode());
        assertEquals(403, assertThrows(ApiException.class, () -> service.review(UUID.randomUUID(),
                new QaAccessService.Review(QaAccessStatus.APPROVED, QaAccessStatus.PENDING))).statusCode());
        verify(users, never()).save(any());
    }

    @Test
    void approvedManagerCanApproveWithoutElevatingRole() {
        AppUser manager = caller(Role.QA, QaAccessStatus.APPROVED, true);
        AppUser applicant = target(QaAccessStatus.PENDING);
        assertTrue(service.access().canManageAccounts());
        var result = service.review(applicant.getId(), new QaAccessService.Review(QaAccessStatus.APPROVED, QaAccessStatus.PENDING));
        assertEquals(QaAccessStatus.APPROVED, result.status());
        assertEquals(Role.QA, applicant.getRole());
        assertFalse(applicant.isQaAccountManager());
        assertEquals(manager.getId(), result.reviewedBy());
        assertNotNull(result.reviewedAt());
        verify(tokens, never()).evict(any());
    }

    @Test
    void suspendedManagerHasNoAuthority() {
        caller(Role.QA, QaAccessStatus.SUSPENDED, true);
        assertFalse(service.access().canUseQa());
        assertFalse(service.access().canManageAccounts());
        assertEquals(403, assertThrows(ApiException.class, () -> service.accounts(0)).statusCode());
    }

    @Test
    void existingAccountCanRequestOnlyPendingWithoutChangingItsRole() {
        AppUser user = caller(Role.TUTOR, null, false);
        when(users.save(any())).thenAnswer(call -> call.getArgument(0));
        assertEquals("NOT_REQUESTED", service.access().status());
        assertEquals("PENDING", service.request().status());
        assertEquals(Role.TUTOR, user.getRole());
        assertFalse(user.isQaAccountManager());
        assertNotNull(user.getQaRequestedAt());
        assertEquals("PENDING", service.request().status());
        verify(users, times(1)).save(user);
    }

    @ParameterizedTest
    @EnumSource(value = QaAccessStatus.class, names = {"REJECTED", "SUSPENDED"})
    void requestingAgainCannotClearAnAdministratorsDecision(QaAccessStatus status) {
        caller(Role.QA, status, false);
        assertEquals(status.name(), service.request().status());
        verify(users, never()).save(any());
    }

    @Test
    void suspensionInvalidatesExistingSessionsAndRecordsReviewer() {
        AppUser manager = caller(Role.STAFF, null, false);
        AppUser applicant = target(QaAccessStatus.APPROVED);
        service.review(applicant.getId(), new QaAccessService.Review(QaAccessStatus.SUSPENDED, QaAccessStatus.APPROVED));
        assertEquals(4, applicant.getTokenVersion());
        assertEquals(manager.getId(), applicant.getQaReviewedBy());
        verify(tokens).evict(applicant.getId());
    }

    @Test
    void staleDecisionIsRejectedWithoutOverwritingTheCurrentState() {
        caller(Role.STAFF, null, false);
        AppUser applicant = target(QaAccessStatus.APPROVED);
        assertEquals(409, assertThrows(ApiException.class, () -> service.review(applicant.getId(),
                new QaAccessService.Review(QaAccessStatus.REJECTED, QaAccessStatus.PENDING))).statusCode());
        assertEquals(QaAccessStatus.APPROVED, applicant.getQaAccessStatus());
        verify(users, never()).save(any());
    }

    @Test
    void accountManagerCannotBeSuspendedThroughTesterApprovalApi() {
        caller(Role.STAFF, null, false);
        AppUser manager = target(QaAccessStatus.APPROVED);
        manager.setQaAccountManager(true);
        assertThrows(ApiException.class, () -> service.review(manager.getId(),
                new QaAccessService.Review(QaAccessStatus.SUSPENDED, QaAccessStatus.APPROVED)));
        verify(users, never()).save(any());
    }

    @Test
    void invalidTransitionIsRejectedAndSuspendedAccountCanBeReapproved() {
        caller(Role.STAFF, null, false);
        AppUser applicant = target(QaAccessStatus.SUSPENDED);
        assertThrows(ApiException.class, () -> service.review(applicant.getId(),
                new QaAccessService.Review(QaAccessStatus.REJECTED, QaAccessStatus.SUSPENDED)));
        assertEquals(QaAccessStatus.APPROVED, service.review(applicant.getId(),
                new QaAccessService.Review(QaAccessStatus.APPROVED, QaAccessStatus.SUSPENDED)).status());
    }

    @Test
    void deletedCallerIsUnauthenticatedEvenWithAValidClaim() {
        when(current.require()).thenReturn(new CurrentUser(UUID.randomUUID(), Role.STAFF, null));
        assertEquals(401, assertThrows(ApiException.class, service::access).statusCode());
        assertEquals(401, assertThrows(ApiException.class, service::requireQa).statusCode());
        assertEquals(401, assertThrows(ApiException.class, () -> service.accounts(0)).statusCode());
    }

    @Test
    void adventureSkipCoversApprovedQaStaffAndSharedTestAccountsOnly() {
        AppUser approved = AppUser.builder().id(UUID.randomUUID()).role(Role.QA).qaAccessStatus(QaAccessStatus.APPROVED).build();
        AppUser pending = AppUser.builder().id(UUID.randomUUID()).role(Role.QA).qaAccessStatus(QaAccessStatus.PENDING).build();
        AppUser staff = AppUser.builder().id(UUID.randomUUID()).role(Role.STAFF).build();
        AppUser testParent = AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).qaTestAccount(true).build();
        AppUser customer = AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).build();
        for (AppUser user : new AppUser[] {approved, pending, staff, testParent, customer}) {
            when(users.findByIdAndDeletedAtIsNull(user.getId())).thenReturn(Optional.of(user));
        }
        assertTrue(service.isQaOrTestAccount(approved.getId()));
        assertTrue(service.isQaOrTestAccount(staff.getId()));
        assertTrue(service.isQaOrTestAccount(testParent.getId()));
        assertFalse(service.isQaOrTestAccount(pending.getId()));
        assertFalse(service.isQaOrTestAccount(customer.getId()));
        assertFalse(service.isQaOrTestAccount(UUID.randomUUID()));
        assertFalse(service.isQaOrTestAccount(null));
        assertFalse(service.canUseQa(testParent.getId()));
    }
}
