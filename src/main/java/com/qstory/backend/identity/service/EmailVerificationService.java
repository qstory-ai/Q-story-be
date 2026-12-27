package com.qstory.backend.identity.service;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.util.DigestUtil;
import com.qstory.backend.common.util.SecureTokenGenerator;
import com.qstory.backend.identity.dto.EmailVerificationResponses;
import com.qstory.backend.identity.entity.EmailVerification;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.repository.EmailVerificationRepository;
import com.qstory.backend.identity.util.AuthValidator;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 가입 이메일 인증(158).
 *
 * <ol>
 *   <li>send - 6자리 코드를 메일로 보낸다. 이미 가입된 이메일이면 409로 거절한다. 같은 주소는 60초에 한 번, 1시간에 5번까지.</li>
 *   <li>confirm - 코드를 맞히면 30분짜리 인증 토큰을 준다. 한 코드는 5번까지 틀릴 수 있다.</li>
 *   <li>consume - 가입(AuthService.registerAccount)이 같은 트랜잭션에서 토큰을 쓴다. 가입이 실패하면 함께 되돌아가 다시 쓸 수 있다.</li>
 * </ol>
 *
 * <p>qstory.email-verification.required가 켜져 있고 메일 서버가 설정돼 있을 때만 가입이 토큰을 요구한다. 그래서 FE와 BE를
 * 어느 순서로 배포해도 가입이 막히지 않는다. 코드·토큰 원본과 받는 주소는 로그에 남기지 않는다.
 *
 * <p>겨울방학 사전신청(187)의 비회원 신청도 같은 코드와 토큰을 쓴다. send에 purpose=winter-prereg를 주면 가입 설정과 상관없이
 * 메일 서버만 있으면 코드를 보내고, 신청은 consumeStrict로 토큰을 꼭 쓴다. 가입 경로(consume)는 그대로다.
 * 사전신청 코드는 이미 가입된 이메일에도 보낸다. 이 브라우저에 로그인하지 않은 기존 회원도 이메일 인증만으로 신청하게 하려는 것이다.
 */
@Service
public class EmailVerificationService {

    private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);
    static final Duration CODE_TTL = Duration.ofMinutes(10);
    static final Duration TOKEN_TTL = Duration.ofMinutes(30);
    static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    static final int HOURLY_SEND_LIMIT = 5;
    static final int MAX_ATTEMPTS = 5;
    private static final Duration RETENTION = Duration.ofDays(1);
    /** send의 purpose. 이 값이면 사전신청 인증 코드로 보낸다. */
    public static final String PURPOSE_WINTER_PREREG = "winter-prereg";
    static final String EMAIL_TAKEN_MESSAGE = "이미 가입된 이메일이에요. 로그인하거나 비밀번호 찾기를 이용해 주세요.";

    private final EmailVerificationRepository verifications;
    private final AppUserRepository users;
    private final EmailVerificationMailer mailer;
    private final SecureTokenGenerator tokenGenerator;
    private final boolean required;
    private final Executor mailExecutor;
    private final SecureRandom random = new SecureRandom();

    public EmailVerificationService(EmailVerificationRepository verifications, AppUserRepository users,
            EmailVerificationMailer mailer, SecureTokenGenerator tokenGenerator,
            @Value("${qstory.email-verification.required:false}") boolean required,
            @Qualifier("accountMailExecutor") Executor mailExecutor) {
        this.verifications = verifications;
        this.users = users;
        this.mailer = mailer;
        this.tokenGenerator = tokenGenerator;
        this.required = required;
        this.mailExecutor = mailExecutor;
    }

    /** 가입이 인증을 요구하는지. 설정이 켜져 있어도 메일을 보낼 수 없으면 false. */
    public boolean enabled() {
        return required && mailer.available();
    }

    /** 메일 서버가 있어 코드를 보낼 수 있는지. 사전신청 비회원 인증은 이것만 본다. */
    public boolean mailAvailable() {
        return mailer.available();
    }

    public EmailVerificationResponses.Status status() {
        return new EmailVerificationResponses.Status(enabled());
    }

    /**
     * 트랜잭션 없이 돈다. 행을 저장하면 바로 답하고 메일은 accountMailExecutor에서 보낸다.
     * 12/23 dev에서 한동안 쉬었다가 처음 보내는 메일이 SMTP에서 35~45초 멈췄다. 그동안 가입 화면이 아무 반응 없이 기다렸다.
     * 그래서 기다리지 않고, 멈추거나 실패하면 한 번 더 보낸다. 두 번 다 실패하면 행을 지워 다시 받기 횟수에 세지 않는다.
     */
    public EmailVerificationResponses.Sent send(String rawEmail) {
        return send(rawEmail, null);
    }

    /**
     * purpose가 winter-prereg면 가입 인증 설정(required)을 보지 않고 메일 서버만 확인한다. 메일 문구도 사전신청용이다.
     * 그 밖의 값이나 null은 지금까지의 가입 인증과 같다.
     */
    public EmailVerificationResponses.Sent send(String rawEmail, String purpose) {
        boolean prereg = isWinterPrereg(purpose);
        if (prereg ? !mailer.available() : !enabled()) {
            throw ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_UNAVAILABLE, "지금은 이메일 인증을 쓸 수 없어요.", 503);
        }
        String email = normalize(rawEmail);
        // 가입 인증은 이미 가입된 이메일에 코드를 보내지 않는다. 사전신청은 기존 회원도 받으니 보낸다.
        // 같은 주소로 계속 보내는 것은 아래 재전송 간격과 시간당 횟수가 막는다.
        if (!prereg && users.existsActiveEmail(email)) {
            throw ApiException.contractError(ErrorCode.EMAIL_ALREADY_REGISTERED, EMAIL_TAKEN_MESSAGE);
        }
        Instant now = Instant.now();
        EmailVerification latest = verifications.findTopByEmailOrderByCreatedAtDesc(email).orElse(null);
        if (latest != null && latest.getCreatedAt().isAfter(now.minus(RESEND_COOLDOWN))) {
            long wait = Math.max(1, Duration.between(now, latest.getCreatedAt().plus(RESEND_COOLDOWN)).toSeconds());
            throw ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_LIMITED, wait + "초 뒤에 다시 받을 수 있어요.", 429);
        }
        if (verifications.countByEmailAndCreatedAtAfter(email, now.minus(Duration.ofHours(1))) >= HOURLY_SEND_LIMIT) {
            throw ApiException.contractError(
                    ErrorCode.EMAIL_VERIFICATION_LIMITED, "인증 코드를 너무 많이 받았어요. 1시간 뒤에 다시 시도해 주세요.", 429);
        }
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        EmailVerification row = new EmailVerification();
        row.setId(UUID.randomUUID());
        row.setEmail(email);
        row.setCodeHash(codeHash(row.getId(), code));
        row.setAttempts(0);
        row.setExpiresAt(now.plus(CODE_TTL));
        row.setCreatedAt(now);
        verifications.saveAndFlush(row);
        try {
            mailExecutor.execute(() -> deliver(row.getId(), email, code, prereg));
        } catch (RejectedExecutionException full) {
            verifications.deleteById(row.getId());
            log.warn("email-verification.queue-full");
            throw ApiException.contractError(
                    ErrorCode.EMAIL_VERIFICATION_UNAVAILABLE, "인증 메일을 보내지 못했어요. 잠시 후 다시 시도해 주세요.", 503);
        }
        return new EmailVerificationResponses.Sent(CODE_TTL.toSeconds(), RESEND_COOLDOWN.toSeconds());
    }

    static final int SEND_TRIES = 2;

    /** 메일 풀에서 돈다. 받는 주소와 코드는 로그에 남기지 않고, 실패 원인은 가장 안쪽 예외의 종류와 문구만 남긴다. */
    void deliver(UUID rowId, String email, String code) {
        deliver(rowId, email, code, false);
    }

    void deliver(UUID rowId, String email, String code, boolean prereg) {
        long started = System.nanoTime();
        for (int attempt = 1; attempt <= SEND_TRIES; attempt++) {
            try {
                if (prereg) {
                    mailer.sendWinterPreregCode(email, code, CODE_TTL.toMinutes());
                } else {
                    mailer.send(email, code, CODE_TTL.toMinutes());
                }
                log.info("email-verification.sent attempt={} ms={}", attempt, (System.nanoTime() - started) / 1_000_000);
                return;
            } catch (Exception error) {
                Throwable root = error;
                while (root.getCause() != null && root.getCause() != root) root = root.getCause();
                log.warn("email-verification.send-failed attempt={} ms={} reason={} root={}: {}", attempt,
                        (System.nanoTime() - started) / 1_000_000, error.getClass().getSimpleName(),
                        root.getClass().getSimpleName(), root.getMessage());
            }
        }
        try {
            verifications.deleteById(rowId);
        } catch (Exception ignored) {
            log.warn("email-verification.cleanup-failed");
        }
    }

    /** 틀린 횟수는 예외를 던져도 남아야 하므로 ApiException에 되돌리지 않는다(이 메서드는 다른 것을 바꾸지 않는다). */
    @Transactional(noRollbackFor = ApiException.class)
    public EmailVerificationResponses.Verified confirm(String rawEmail, String rawCode) {
        String email = normalize(rawEmail);
        String code = rawCode == null ? "" : rawCode.replaceAll("\\s", "");
        if (!code.matches("\\d{6}")) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "6자리 숫자 코드를 입력해 주세요.");
        }
        EmailVerification row = verifications.findTopByEmailOrderByCreatedAtDesc(email)
                .flatMap(latest -> verifications.lockById(latest.getId()))
                .orElseThrow(EmailVerificationService::expired);
        Instant now = Instant.now();
        if (row.getVerifiedAt() != null || row.getExpiresAt().isBefore(now)) throw expired();
        if (row.getAttempts() >= MAX_ATTEMPTS) throw locked();
        if (!DigestUtil.constantTimeEquals(row.getCodeHash(), codeHash(row.getId(), code))) {
            row.setAttempts(row.getAttempts() + 1);
            int left = MAX_ATTEMPTS - row.getAttempts();
            if (left <= 0) throw locked();
            throw ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_CODE_MISMATCH,
                    "인증 코드가 맞지 않아요. " + left + "번 더 시도할 수 있어요.");
        }
        String token = tokenGenerator.generate();
        row.setVerifiedAt(now);
        row.setTokenHash(DigestUtil.sha256Hex(token));
        row.setTokenExpiresAt(now.plus(TOKEN_TTL));
        return new EmailVerificationResponses.Verified(token, TOKEN_TTL.toSeconds());
    }

    /**
     * 가입 때 부른다(같은 트랜잭션). 인증한 시각을 돌려주고, 인증 없이 가입해도 되면 null.
     * 인증을 요구할 때는 토큰이 없거나, 다른 주소의 것이거나, 만료·사용됐으면 거절한다.
     */
    @Transactional
    public Instant consume(String rawEmail, String token) {
        boolean mustVerify = enabled();
        if (token == null || token.isBlank()) {
            if (mustVerify) {
                throw ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_REQUIRED, "이메일 인증을 먼저 해 주세요.");
            }
            return null;
        }
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();
        EmailVerification row = verifications.lockByTokenHash(DigestUtil.sha256Hex(token.trim())).orElse(null);
        boolean usable = row != null && row.getEmail().equals(email) && row.getConsumedAt() == null
                && row.getTokenExpiresAt() != null && row.getTokenExpiresAt().isAfter(now);
        if (!usable) {
            if (mustVerify) {
                throw ApiException.contractError(
                        ErrorCode.EMAIL_VERIFICATION_EXPIRED, "이메일 인증이 만료됐어요. 인증 코드를 다시 받아 주세요.", 410);
            }
            return null;
        }
        row.setConsumedAt(now);
        return row.getVerifiedAt();
    }

    /**
     * 사전신청 비회원 신청 때 부른다(같은 트랜잭션). 가입 인증 설정과 상관없이 토큰을 꼭 요구한다.
     * 토큰이 없으면 400, 다른 주소의 것이거나 만료·사용됐으면 410으로 거절한다. 신청이 실패하면 함께 되돌아가 다시 쓸 수 있다.
     */
    @Transactional
    public Instant consumeStrict(String rawEmail, String token) {
        if (token == null || token.isBlank()) {
            throw ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_REQUIRED, "이메일 인증을 먼저 해 주세요.");
        }
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(Locale.ROOT);
        Instant now = Instant.now();
        EmailVerification row = verifications.lockByTokenHash(DigestUtil.sha256Hex(token.trim())).orElse(null);
        boolean usable = row != null && row.getEmail().equals(email) && row.getConsumedAt() == null
                && row.getTokenExpiresAt() != null && row.getTokenExpiresAt().isAfter(now);
        if (!usable) {
            throw ApiException.contractError(
                    ErrorCode.EMAIL_VERIFICATION_EXPIRED, "이메일 인증이 만료됐어요. 인증 코드를 다시 받아 주세요.", 410);
        }
        row.setConsumedAt(now);
        return row.getVerifiedAt();
    }

    static boolean isWinterPrereg(String purpose) {
        return purpose != null && PURPOSE_WINTER_PREREG.equalsIgnoreCase(purpose.trim());
    }

    /** 하루 지난 인증 기록을 지운다 - 가입하지 않은 사람의 이메일을 오래 들고 있지 않는다. */
    @Scheduled(cron = "0 15 * * * *", zone = "Asia/Seoul")
    @Transactional
    public void purgeOld() {
        int removed = verifications.deleteCreatedBefore(Instant.now().minus(RETENTION));
        if (removed > 0) log.info("email-verification.purged count={}", removed);
    }

    private static String normalize(String rawEmail) {
        if (!AuthValidator.isValidEmail(rawEmail)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "올바른 이메일 주소를 입력해 주세요.");
        }
        return rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    /** 행 id를 섞어 같은 코드라도 행마다 해시가 다르게 한다. */
    static String codeHash(UUID id, String code) {
        return DigestUtil.sha256Hex(id + ":" + code);
    }

    private static ApiException expired() {
        return ApiException.contractError(
                ErrorCode.EMAIL_VERIFICATION_EXPIRED, "인증 코드가 만료됐어요. 코드를 다시 받아 주세요.", 410);
    }

    private static ApiException locked() {
        return ApiException.contractError(
                ErrorCode.EMAIL_VERIFICATION_LIMITED, "인증 코드를 여러 번 틀렸어요. 코드를 다시 받아 주세요.", 429);
    }
}
