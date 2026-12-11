package com.qstory.backend.identity.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class PasswordResetMailServiceTest {

    private final EmailVerificationMailer mailer = mock(EmailVerificationMailer.class);
    private final Executor direct = Runnable::run;
    private final PasswordResetMailService service =
            new PasswordResetMailService(mailer, direct, "https://dev.qstory.ai.kr/");
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void mailOn() {
        when(mailer.available()).thenReturn(true);
    }

    @AfterEach
    void clearSync() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void sendsLinkToWebResetPage() throws Exception {
        service.sendAfterCommit(userId, " a@b.co ", "tok+/=", 30);
        verify(mailer).sendPasswordReset("a@b.co", "https://dev.qstory.ai.kr/reset-password?token=tok%2B%2F%3D", 30);
    }

    @Test
    void waitsForCommitInsideTransaction() throws Exception {
        TransactionSynchronizationManager.initSynchronization();
        service.sendAfterCommit(userId, "a@b.co", "tok", 30);
        verify(mailer, never()).sendPasswordReset(anyString(), anyString(), anyLong());

        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        assertEquals(1, syncs.size());
        syncs.get(0).afterCommit();
        verify(mailer).sendPasswordReset(eq("a@b.co"), anyString(), eq(30L));
    }

    @Test
    void skipsWhenNoEmailOrMailOff() throws Exception {
        service.sendAfterCommit(userId, null, "tok", 30);
        service.sendAfterCommit(userId, " ", "tok", 30);
        when(mailer.available()).thenReturn(false);
        service.sendAfterCommit(userId, "a@b.co", "tok", 30);
        verify(mailer, never()).sendPasswordReset(anyString(), anyString(), anyLong());
    }

    @Test
    void swallowsSendFailureAndFullQueue() throws Exception {
        doThrow(new jakarta.mail.MessagingException("boom")).when(mailer).sendPasswordReset(anyString(), anyString(), anyLong());
        service.sendAfterCommit(userId, "a@b.co", "tok", 30);

        Executor full = task -> { throw new RejectedExecutionException("full"); };
        new PasswordResetMailService(mailer, full, "https://demo.qstory.ai.kr").sendAfterCommit(userId, "a@b.co", "tok", 30);
    }
}
