package com.qstory.backend.identity.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 비밀번호 재설정 링크 메일(158). AuthService.requestPasswordReset이 토큰을 저장한 뒤 부른다.
 *
 * <p>토큰 행이 커밋된 뒤에 authMailExecutor에서 보낸다. 그래서 링크가 DB에 없는 토큰을 가리키지 않고,
 * 요청 응답 시간이 메일 발송에 따라 달라지지 않는다(있는 아이디인지 시간으로 알 수 없게). 원본 토큰과 받는 주소는
 * 어떤 로그에도 남기지 않는다. userId와 결과만 남긴다.
 */
@Service
public class PasswordResetMailService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailService.class);

    private final EmailVerificationMailer mailer;
    private final Executor executor;
    private final String webBaseUrl;

    public PasswordResetMailService(EmailVerificationMailer mailer,
            @Qualifier("authMailExecutor") Executor executor,
            @Value("${QSTORY_WEB_BASE_URL:https://demo.qstory.ai.kr}") String webBaseUrl) {
        this.mailer = mailer;
        this.executor = executor;
        String base = webBaseUrl == null ? "" : webBaseUrl.trim();
        this.webBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /** 트랜잭션 안이면 커밋 뒤에, 밖이면 바로 발송을 예약한다. 메일을 보낼 수 없으면 userId만 남기고 끝낸다. */
    public void sendAfterCommit(UUID userId, String email, String rawToken, long validMinutes) {
        if (email == null || email.isBlank() || !mailer.available()) {
            log.warn("password-reset.mail-skipped userId={} reason={}", userId,
                    email == null || email.isBlank() ? "no-email" : "mail-unavailable");
            return;
        }
        Runnable task = () -> submit(userId, email.trim(), link(rawToken), validMinutes);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    String link(String rawToken) {
        return webBaseUrl + "/reset-password?token=" + URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
    }

    private void submit(UUID userId, String to, String link, long validMinutes) {
        try {
            executor.execute(() -> {
                try {
                    mailer.sendPasswordReset(to, link, validMinutes);
                    log.info("password-reset.mail-sent userId={}", userId);
                } catch (Exception error) {
                    log.warn("password-reset.mail-failed userId={} reason={}", userId, error.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException full) {
            log.warn("password-reset.mail-failed userId={} reason=queue-full", userId);
        }
    }
}
