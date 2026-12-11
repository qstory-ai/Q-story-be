package com.qstory.backend.identity.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.OAuthProvider;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.dto.ConsentPayload;
import com.qstory.backend.identity.dto.OAuthLoginRequest;
import com.qstory.backend.identity.dto.SignupOrganizationOwnerRequest;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.JwtService;
import com.qstory.backend.identity.service.oauth.GoogleOAuthVerifier;
import com.qstory.backend.identity.util.AuthValidator;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class AuthServiceConsentTest {

    private static final ConsentPayload OK = new ConsentPayload("2026-10-v2", true, true, true, true, true);

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final GoogleOAuthVerifier google = mock(GoogleOAuthVerifier.class);
    private final ConsentService consents = mock(ConsentService.class);
    private final EmailVerificationService emailVerification = mock(EmailVerificationService.class);
    private final AuthService service = new AuthService(
            users, null, null, mock(AuthValidator.class), mock(PasswordEncoder.class), mock(JwtService.class),
            google, null, null, null, null, mock(UserSummaryFactory.class), null, null, consents,
            mock(com.qstory.backend.identity.security.TokenVersionCheck.class), null, emailVerification, mock(PasswordResetMailService.class));

    private SignupOrganizationOwnerRequest signup(ConsentPayload consent) {
        return new SignupOrganizationOwnerRequest("loginid", "a@b.co", "password1", "이름", consent);
    }

    private void consentsRejectMissing() {
        doThrow(ApiException.contractError(ErrorCode.CONSENT_REQUIRED, "x")).when(consents).requireSignupConsents(any(), any());
    }

    /** 계정 생성과 동의 기록이 한 트랜잭션이어야 동의 저장 실패 시 계정 행이 남지 않는다. */
    @Test
    void accountCreatingEntryPointsAreTransactional() throws Exception {
        for (String name : new String[] {"signupOrganizationOwner", "signupParent", "signupTutor", "signupQa"}) {
            org.junit.jupiter.api.Assertions.assertNotNull(
                    AuthService.class.getMethod(name, SignupOrganizationOwnerRequest.class)
                            .getAnnotation(org.springframework.transaction.annotation.Transactional.class), name);
        }
        org.junit.jupiter.api.Assertions.assertNotNull(
                AuthService.class.getMethod("loginOrSignupWithOAuth", OAuthProvider.class, OAuthLoginRequest.class)
                        .getAnnotation(org.springframework.transaction.annotation.Transactional.class));
    }

    @Test
    void signupWithoutConsentIsRejectedBeforeSaving() {
        consentsRejectMissing();
        ApiException e = assertThrows(ApiException.class, () -> service.signupParent(signup(null)));
        assertEquals(ErrorCode.CONSENT_REQUIRED, e.code());
        verify(users, never()).saveOrThrowDuplicate(any(), anyString());
    }

    @Test
    void signupWithConsentRecordsIt() {
        when(users.saveOrThrowDuplicate(any(), anyString())).thenAnswer(i -> i.getArgument(0));
        service.signupParent(signup(OK));
        verify(consents).recordSignup(any(AppUser.class), eq(OK), eq("SIGNUP"));
    }

    @Test
    void qaSignupAlwaysStartsPendingWithNoManagementPrivileges() {
        when(users.saveOrThrowDuplicate(any(), anyString())).thenAnswer(call -> {
            AppUser user = call.getArgument(0);
            assertEquals(Role.QA, user.getRole());
            assertEquals(com.qstory.backend.identity.QaAccessStatus.PENDING, user.getQaAccessStatus());
            org.junit.jupiter.api.Assertions.assertFalse(user.isQaAccountManager());
            org.junit.jupiter.api.Assertions.assertNotNull(user.getQaRequestedAt());
            return user;
        });
        service.signupQa(signup(null));
        verify(users).saveOrThrowDuplicate(any(), anyString());
        org.mockito.Mockito.verifyNoInteractions(consents);
    }

    @Test
    void existingOAuthAccountLogsInWithoutConsents() {
        when(google.verify("tok")).thenReturn(new GoogleOAuthVerifier.GoogleIdentity("sub", "a@b.co", "이름"));
        AppUser existing = AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT).build();
        when(users.findByOauthProviderAndOauthSubjectAndDeletedAtIsNull(OAuthProvider.GOOGLE, "sub")).thenReturn(Optional.of(existing));
        service.loginOrSignupWithOAuth(OAuthProvider.GOOGLE, new OAuthLoginRequest("tok", null, null));
        verify(consents, never()).requireSignupConsents(any(), any());
    }

    @Test
    void newOAuthAccountRequiresConsents() {
        consentsRejectMissing();
        when(google.verify("tok")).thenReturn(new GoogleOAuthVerifier.GoogleIdentity("sub", "a@b.co", "이름"));
        when(users.findByOauthProviderAndOauthSubjectAndDeletedAtIsNull(OAuthProvider.GOOGLE, "sub")).thenReturn(Optional.empty());
        ApiException e = assertThrows(ApiException.class, () -> service.loginOrSignupWithOAuth(
                OAuthProvider.GOOGLE, new OAuthLoginRequest("tok", Role.PARENT, null)));
        assertEquals(ErrorCode.CONSENT_REQUIRED, e.code());
        verify(users, never()).saveOrThrowDuplicate(any(), anyString());
    }

    @Test
    void newOAuthAccountRecordsConsents() {
        when(google.verify("tok")).thenReturn(new GoogleOAuthVerifier.GoogleIdentity("sub", "a@b.co", "이름"));
        when(users.findByOauthProviderAndOauthSubjectAndDeletedAtIsNull(OAuthProvider.GOOGLE, "sub")).thenReturn(Optional.empty());
        when(users.saveOrThrowDuplicate(any(), anyString())).thenAnswer(i -> i.getArgument(0));
        service.loginOrSignupWithOAuth(OAuthProvider.GOOGLE, new OAuthLoginRequest("tok", Role.PARENT, OK));
        verify(consents).recordSignup(any(AppUser.class), eq(OK), eq("OAUTH_SIGNUP"));
    }

    /** 업무용 전화번호는 기관 관리자 가입에서만 숫자로 저장하고, 다른 역할이 보내면 버린다. */
    @Test
    void workPhoneIsStoredOnlyForDirectorSignup() {
        java.util.List<AppUser> saved = new java.util.ArrayList<>();
        when(users.saveOrThrowDuplicate(any(), anyString())).thenAnswer(call -> {
            AppUser user = call.getArgument(0);
            saved.add(user);
            return user;
        });
        service.signupOrganizationOwner(
                new SignupOrganizationOwnerRequest("director", "a@b.co", "password1", "원장", OK, "02-1234-5678"));
        service.signupParent(
                new SignupOrganizationOwnerRequest("parent1", "p@b.co", "password1", "엄마", OK, "010-1234-5678"));
        assertEquals("0212345678", saved.get(0).getWorkPhone());
        assertEquals(null, saved.get(1).getWorkPhone());
    }

    @Test
    void directorSignupWithBadWorkPhoneIsRejectedBeforeSaving() {
        ApiException e = assertThrows(ApiException.class, () -> service.signupOrganizationOwner(
                new SignupOrganizationOwnerRequest("director", "a@b.co", "password1", "원장", OK, "12-34")));
        assertEquals(ErrorCode.VALIDATION_FAILED, e.code());
        verify(users, never()).saveOrThrowDuplicate(any(), anyString());
    }

    /** 이메일 인증(158) - 고객 가입은 토큰을 쓰고 인증 시각을 남긴다. */
    @Test
    void customerSignupConsumesEmailVerificationToken() {
        java.time.Instant verifiedAt = java.time.Instant.parse("2026-12-09T01:00:00Z");
        when(emailVerification.consume("p@b.co", "tok")).thenReturn(verifiedAt);
        when(users.saveOrThrowDuplicate(any(), anyString())).thenAnswer(i -> i.getArgument(0));
        service.signupParent(new SignupOrganizationOwnerRequest("parent1", " P@b.co ", "password1", "엄마", OK, null, "tok"));
        verify(users).saveOrThrowDuplicate(org.mockito.ArgumentMatchers.argThat(u -> verifiedAt.equals(u.getEmailVerifiedAt())), anyString());
    }

    /** 이미 가입된 이메일은 새 고객 계정에 쓸 수 없다(158). 토큰도 쓰지 않는다. */
    @Test
    void customerSignupWithRegisteredEmailIsRejected() {
        when(users.existsActiveEmail("p@b.co")).thenReturn(true);
        ApiException e = assertThrows(ApiException.class, () -> service.signupParent(
                new SignupOrganizationOwnerRequest("parent1", " P@b.co ", "password1", "엄마", OK, null, "tok")));
        assertEquals(ErrorCode.EMAIL_ALREADY_REGISTERED, e.code());
        verify(users, never()).saveOrThrowDuplicate(any(), anyString());
        org.mockito.Mockito.verifyNoInteractions(emailVerification);
    }

    @Test
    void signupIsRejectedBeforeSavingWhenVerificationFails() {
        when(emailVerification.consume(any(), any()))
                .thenThrow(ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_REQUIRED, "x"));
        ApiException e = assertThrows(ApiException.class, () -> service.signupTutor(signup(OK)));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_REQUIRED, e.code());
        verify(users, never()).saveOrThrowDuplicate(any(), anyString());
    }

    @Test
    void qaSignupSkipsEmailVerification() {
        when(users.saveOrThrowDuplicate(any(), anyString())).thenAnswer(i -> i.getArgument(0));
        service.signupQa(signup(null));
        org.mockito.Mockito.verifyNoInteractions(emailVerification);
    }

    @Test
    void oauthSignupWithProviderEmailCountsAsVerified() {
        when(google.verify("tok")).thenReturn(new GoogleOAuthVerifier.GoogleIdentity("sub", "a@b.co", "이름"));
        when(users.findByOauthProviderAndOauthSubjectAndDeletedAtIsNull(OAuthProvider.GOOGLE, "sub")).thenReturn(Optional.empty());
        when(users.saveOrThrowDuplicate(any(), anyString())).thenAnswer(i -> i.getArgument(0));
        service.loginOrSignupWithOAuth(OAuthProvider.GOOGLE, new OAuthLoginRequest("tok", Role.PARENT, OK));
        verify(users).saveOrThrowDuplicate(org.mockito.ArgumentMatchers.argThat(u -> u.getEmailVerifiedAt() != null), anyString());
        org.mockito.Mockito.verifyNoInteractions(emailVerification);
    }
}
