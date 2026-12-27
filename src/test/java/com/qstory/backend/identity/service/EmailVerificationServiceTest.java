package com.qstory.backend.identity.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.util.DigestUtil;
import com.qstory.backend.common.util.SecureTokenGenerator;
import com.qstory.backend.identity.entity.EmailVerification;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.repository.EmailVerificationRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EmailVerificationServiceTest {

    private final EmailVerificationRepository repo = mock(EmailVerificationRepository.class);
    private final EmailVerificationMailer mailer = mock(EmailVerificationMailer.class);
    private final SecureTokenGenerator tokens = mock(SecureTokenGenerator.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final EmailVerificationService service = new EmailVerificationService(repo, users, mailer, tokens, true, Runnable::run);

    @BeforeEach
    void mailOn() {
        when(mailer.available()).thenReturn(true);
        when(repo.findTopByEmailOrderByCreatedAtDesc(anyString())).thenReturn(Optional.empty());
    }

    private EmailVerification row(String email, String code, Instant createdAt) {
        EmailVerification v = new EmailVerification();
        v.setId(UUID.randomUUID());
        v.setEmail(email);
        v.setCodeHash(EmailVerificationService.codeHash(v.getId(), code));
        v.setExpiresAt(createdAt.plus(EmailVerificationService.CODE_TTL));
        v.setCreatedAt(createdAt);
        return v;
    }

    private void latestIs(EmailVerification v) {
        when(repo.findTopByEmailOrderByCreatedAtDesc(v.getEmail())).thenReturn(Optional.of(v));
        when(repo.lockById(v.getId())).thenReturn(Optional.of(v));
    }

    @Test
    void refusesEmailThatIsAlreadyRegistered() throws Exception {
        when(users.existsActiveEmail("taken@b.co")).thenReturn(true);
        ApiException e = assertThrows(ApiException.class, () -> service.send(" Taken@B.co "));
        assertEquals(ErrorCode.EMAIL_ALREADY_REGISTERED, e.code());
        assertEquals(409, e.statusCode());
        verify(repo, never()).saveAndFlush(any());
        verify(mailer, never()).send(anyString(), anyString(), anyLong());
    }

    @Test
    void disabledWhenFlagOffOrMailMissing() {
        assertTrue(service.enabled());
        assertEquals(false, new EmailVerificationService(repo, users, mailer, tokens, false, Runnable::run).enabled());
        when(mailer.available()).thenReturn(false);
        assertEquals(false, service.enabled());
        ApiException e = assertThrows(ApiException.class, () -> service.send("a@b.co"));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_UNAVAILABLE, e.code());
    }

    @Test
    void sendStoresOnlyTheHashAndMailsTheCode() throws Exception {
        AtomicReference<EmailVerification> saved = new AtomicReference<>();
        when(repo.saveAndFlush(any())).thenAnswer(i -> { saved.set(i.getArgument(0)); return i.getArgument(0); });
        AtomicReference<String> mailed = new AtomicReference<>();
        org.mockito.Mockito.doAnswer(i -> { mailed.set(i.getArgument(1)); return null; })
                .when(mailer).send(eq("a@b.co"), anyString(), anyLong());

        var sent = service.send(" A@B.co ");

        assertEquals(600, sent.expiresInSeconds());
        assertEquals(60, sent.resendAfterSeconds());
        assertTrue(mailed.get().matches("\\d{6}"));
        assertEquals("a@b.co", saved.get().getEmail());
        assertEquals(EmailVerificationService.codeHash(saved.get().getId(), mailed.get()), saved.get().getCodeHash());
    }

    @Test
    void resendWithinCooldownIsRefused() {
        latestIs(row("a@b.co", "123456", Instant.now().minusSeconds(10)));
        ApiException e = assertThrows(ApiException.class, () -> service.send("a@b.co"));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_LIMITED, e.code());
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void hourlyCapIsEnforced() {
        when(repo.countByEmailAndCreatedAtAfter(eq("a@b.co"), any())).thenReturn(5L);
        ApiException e = assertThrows(ApiException.class, () -> service.send("a@b.co"));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_LIMITED, e.code());
    }

    @Test
    void failedMailIsRetriedThenTheRowIsDeleted() throws Exception {
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        doThrow(new RuntimeException("smtp down")).when(mailer).send(anyString(), anyString(), anyLong());
        // 화면은 메일을 기다리지 않는다. 뒤에서 두 번 보내 보고 안 되면 행을 지운다.
        service.send("a@b.co");
        verify(mailer, org.mockito.Mockito.times(EmailVerificationService.SEND_TRIES)).send(anyString(), anyString(), anyLong());
        verify(repo).deleteById(any());
    }

    @Test
    void secondTrySucceedsKeepsTheRow() throws Exception {
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        doThrow(new RuntimeException("read timed out")).doNothing().when(mailer).send(anyString(), anyString(), anyLong());
        service.send("a@b.co");
        verify(mailer, org.mockito.Mockito.times(2)).send(anyString(), anyString(), anyLong());
        verify(repo, never()).deleteById(any());
    }

    @Test
    void fullMailQueueAnswers503() {
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        EmailVerificationService busy = new EmailVerificationService(repo, users, mailer, tokens, true,
                task -> { throw new java.util.concurrent.RejectedExecutionException(); });
        ApiException e = assertThrows(ApiException.class, () -> busy.send("a@b.co"));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_UNAVAILABLE, e.code());
        verify(repo).deleteById(any());
    }

    @Test
    void rightCodeIssuesTokenAndWrongCodeCountsAttempts() {
        EmailVerification v = row("a@b.co", "123456", Instant.now());
        latestIs(v);
        ApiException wrong = assertThrows(ApiException.class, () -> service.confirm("a@b.co", "000000"));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_CODE_MISMATCH, wrong.code());
        assertEquals(1, v.getAttempts());

        when(tokens.generate()).thenReturn("raw-token");
        var verified = service.confirm("a@b.co", "123 456");
        assertEquals("raw-token", verified.verificationToken());
        assertEquals(DigestUtil.sha256Hex("raw-token"), v.getTokenHash());
        assertNotNull(v.getVerifiedAt());
        // 맞힌 코드는 다시 쓸 수 없다.
        assertEquals(ErrorCode.EMAIL_VERIFICATION_EXPIRED,
                assertThrows(ApiException.class, () -> service.confirm("a@b.co", "123456")).code());
    }

    @Test
    void fifthWrongTryLocksTheCode() {
        EmailVerification v = row("a@b.co", "123456", Instant.now());
        v.setAttempts(4);
        latestIs(v);
        assertEquals(ErrorCode.EMAIL_VERIFICATION_LIMITED,
                assertThrows(ApiException.class, () -> service.confirm("a@b.co", "000000")).code());
        assertEquals(ErrorCode.EMAIL_VERIFICATION_LIMITED,
                assertThrows(ApiException.class, () -> service.confirm("a@b.co", "123456")).code());
    }

    @Test
    void expiredCodeIsRefused() {
        latestIs(row("a@b.co", "123456", Instant.now().minus(Duration.ofMinutes(11))));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_EXPIRED,
                assertThrows(ApiException.class, () -> service.confirm("a@b.co", "123456")).code());
    }

    private EmailVerification verified(String email, String token) {
        EmailVerification v = row(email, "123456", Instant.now());
        v.setVerifiedAt(Instant.now());
        v.setTokenHash(DigestUtil.sha256Hex(token));
        v.setTokenExpiresAt(Instant.now().plus(EmailVerificationService.TOKEN_TTL));
        when(repo.lockByTokenHash(DigestUtil.sha256Hex(token))).thenReturn(Optional.of(v));
        return v;
    }

    @Test
    void consumeMarksTheTokenUsedOnce() {
        EmailVerification v = verified("a@b.co", "tok");
        assertEquals(v.getVerifiedAt(), service.consume("A@b.co", "tok"));
        assertNotNull(v.getConsumedAt());
        assertEquals(ErrorCode.EMAIL_VERIFICATION_EXPIRED,
                assertThrows(ApiException.class, () -> service.consume("a@b.co", "tok")).code());
    }

    @Test
    void consumeRefusesMissingTokenOrOtherEmail() {
        verified("a@b.co", "tok");
        assertEquals(ErrorCode.EMAIL_VERIFICATION_REQUIRED,
                assertThrows(ApiException.class, () -> service.consume("a@b.co", null)).code());
        assertEquals(ErrorCode.EMAIL_VERIFICATION_EXPIRED,
                assertThrows(ApiException.class, () -> service.consume("other@b.co", "tok")).code());
    }

    @Test
    void consumeIsOptionalWhenVerificationIsOff() {
        when(mailer.available()).thenReturn(false);
        assertNull(service.consume("a@b.co", null));
        assertNull(service.consume("a@b.co", "unknown"));
    }

    // ---- 겨울방학 사전신청(187)

    private final EmailVerificationService signupOff =
            new EmailVerificationService(repo, users, mailer, tokens, false, Runnable::run);

    @Test
    void preregPurposeSendsWhenSignupVerificationIsOffButMailIsOn() throws Exception {
        when(repo.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
        // 가입 경로는 그대로 503이다.
        assertEquals(ErrorCode.EMAIL_VERIFICATION_UNAVAILABLE,
                assertThrows(ApiException.class, () -> signupOff.send("a@b.co")).code());
        assertEquals(ErrorCode.EMAIL_VERIFICATION_UNAVAILABLE,
                assertThrows(ApiException.class, () -> signupOff.send("a@b.co", "signup")).code());

        var sent = signupOff.send(" A@B.co ", " Winter-Prereg ");
        assertEquals(EmailVerificationService.CODE_TTL.toSeconds(), sent.expiresInSeconds());
        verify(mailer).sendWinterPreregCode(eq("a@b.co"), anyString(), eq(10L));
        verify(mailer, never()).send(anyString(), anyString(), anyLong());
    }

    @Test
    void preregPurposeSendsToRegisteredEmailButStillNeedsMail() throws Exception {
        when(users.existsActiveEmail("taken@b.co")).thenReturn(true);
        signupOff.send("taken@b.co", "winter-prereg");
        verify(mailer).sendWinterPreregCode(eq("taken@b.co"), anyString(), eq(10L));
        clearInvocations(repo);
        when(mailer.available()).thenReturn(false);
        assertEquals(ErrorCode.EMAIL_VERIFICATION_UNAVAILABLE,
                assertThrows(ApiException.class, () -> signupOff.send("a@b.co", "winter-prereg")).code());
        assertTrue(!signupOff.mailAvailable());
        verify(repo, never()).saveAndFlush(any());
    }

    @Test
    void consumeStrictNeedsATokenEvenWhenSignupVerificationIsOff() {
        when(mailer.available()).thenReturn(false);
        assertEquals(ErrorCode.EMAIL_VERIFICATION_REQUIRED,
                assertThrows(ApiException.class, () -> signupOff.consumeStrict("a@b.co", " ")).code());
        assertEquals(ErrorCode.EMAIL_VERIFICATION_EXPIRED,
                assertThrows(ApiException.class, () -> signupOff.consumeStrict("a@b.co", "unknown")).code());
        EmailVerification v = verified("a@b.co", "tok");
        assertEquals(ErrorCode.EMAIL_VERIFICATION_EXPIRED,
                assertThrows(ApiException.class, () -> signupOff.consumeStrict("other@b.co", "tok")).code());
        assertNull(v.getConsumedAt());
        assertEquals(v.getVerifiedAt(), signupOff.consumeStrict(" A@b.co ", "tok"));
        assertNotNull(v.getConsumedAt());
        assertEquals(ErrorCode.EMAIL_VERIFICATION_EXPIRED,
                assertThrows(ApiException.class, () -> signupOff.consumeStrict("a@b.co", "tok")).code());
    }

    @Test
    void consumeStrictRefusesExpiredToken() {
        EmailVerification v = verified("a@b.co", "tok");
        v.setTokenExpiresAt(Instant.now().minusSeconds(1));
        assertEquals(ErrorCode.EMAIL_VERIFICATION_EXPIRED,
                assertThrows(ApiException.class, () -> signupOff.consumeStrict("a@b.co", "tok")).code());
    }
}
