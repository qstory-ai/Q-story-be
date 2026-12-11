package com.qstory.backend.parent.pin;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.security.CurrentUser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 부모 계정 비밀번호(숫자 6자리, db/schema/154). 웹에서 아이가 부모 계정으로 로그인된 기기를 쓸 때
 * 부모 리포트를 열기 전에 묻는다. 무료 체험 보호자 코드(TrialGuardianCodeService)와 같은 규칙이다.
 * 숫자는 계정 id를 섞은 해시로만 두고 돌려주지 않는다. 다섯 번 틀리면 5분 동안 막는다.
 *
 * <p>읽기 전용 트랜잭션에서는 select ... for update를 쓰지 않는다. PostgreSQL이 읽기 전용 트랜잭션의
 * 행 잠금을 거절해 500이 난다. 그래서 status는 잠그지 않고 읽고, 실패 횟수를 바꾸는 쓰기 경로만 잠근다.
 */
@Service
public class ParentPinService {
    static final int MAX_FAILURES = 5;
    static final Duration LOCK = Duration.ofMinutes(5);
    /** 소셜 로그인만 쓰는 계정은 계정 비밀번호가 없다. 이 시간 안에 로그인한 토큰이면 비밀번호 확인을 대신한다. */
    static final Duration RECENT_LOGIN = Duration.ofMinutes(10);

    static final String STATUS_SQL = "select parent_pin_hash from app_user where id=? and deleted_at is null";
    static final String LOCK_SQL = "select password_hash,parent_pin_hash,parent_pin_failures,parent_pin_locked_until"
            + " from app_user where id=? and deleted_at is null for update";

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;

    public ParentPinService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
    }

    record PinRow(String passwordHash, String pinHash, int failures, Instant lockedUntil) {}

    /** 비밀번호를 정했는지만 알려 준다. 행을 잠그지 않는다. */
    @Transactional(readOnly = true)
    public Map<String, Object> status(CurrentUser caller) {
        var hashes = jdbc.query(STATUS_SQL, (rs, n) -> {
            String hash = rs.getString(1);
            return hash == null ? "" : hash;
        }, caller.userId());
        if (hashes.isEmpty()) throw missing();
        return Map.of("set", !hashes.get(0).isEmpty());
    }

    /**
     * 비밀번호를 정하거나 바꾼다. 이미 있으면 지금 비밀번호가 맞아야 하고, 틀리면 확인 실패와 같이 센다.
     * 실패 횟수가 롤백되지 않도록 ApiException에도 커밋한다.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Map<String, Object> set(CurrentUser caller, String pin, String currentPin) {
        UUID userId = caller.userId();
        String newHash = pinHash(userId, pin);
        PinRow row = lockRow(userId);
        if (row.pinHash() != null) {
            Instant now = Instant.now();
            if (locked(row.lockedUntil(), now)) throw lockedOut();
            if (!matches(userId, currentPin, row.pinHash())) {
                recordFailure(userId, row.failures(), now);
                throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "지금 비밀번호가 맞지 않아요.");
            }
        }
        jdbc.update("update app_user set parent_pin_hash=?,parent_pin_failures=0,parent_pin_locked_until=null,parent_pin_updated_at=now() where id=?",
                newHash, userId);
        return Map.of("set", true);
    }

    /** 비밀번호를 확인한다. 틀리면 남은 횟수를 알려 주고, 다섯 번째에 5분 동안 막는다. 정하지 않았으면 바로 통과다. */
    @Transactional(noRollbackFor = ApiException.class)
    public Map<String, Object> verify(CurrentUser caller, String pin) {
        UUID userId = caller.userId();
        PinRow row = lockRow(userId);
        if (row.pinHash() == null) return Map.of("verified", true);
        Instant now = Instant.now();
        if (locked(row.lockedUntil(), now)) throw lockedOut();
        String candidate = pinHash(userId, pin);
        if (sameHash(candidate, row.pinHash())) {
            if (row.failures() != 0 || row.lockedUntil() != null) {
                jdbc.update("update app_user set parent_pin_failures=0,parent_pin_locked_until=null where id=?", userId);
            }
            return Map.of("verified", true);
        }
        int failures = recordFailure(userId, row.failures(), now);
        return Map.of("verified", false, "remaining", MAX_FAILURES - failures);
    }

    /**
     * 비밀번호를 잊었을 때 지운다. 계정 비밀번호가 있으면 그것을 확인한다(로그인과 같은 PasswordEncoder).
     * 소셜 로그인만 쓰는 계정은 10분 안에 로그인한 토큰일 때만 지운다. 아니면 다시 로그인하라고 알린다.
     */
    @Transactional
    public Map<String, Object> clear(CurrentUser caller, String password) {
        UUID userId = caller.userId();
        PinRow row = lockRow(userId);
        if (row.passwordHash() != null) {
            if (password == null || password.isEmpty() || !passwordEncoder.matches(password, row.passwordHash())) {
                throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "계정 비밀번호가 맞지 않아요.");
            }
        } else if (!recentlyLoggedIn(caller.authTime(), Instant.now())) {
            throw ApiException.contractError(ErrorCode.FORBIDDEN, "안전을 위해 다시 로그인한 뒤 10분 안에 비밀번호를 지워 주세요.", 403);
        }
        jdbc.update("update app_user set parent_pin_hash=null,parent_pin_failures=0,parent_pin_locked_until=null,parent_pin_updated_at=now() where id=?",
                userId);
        return Map.of("set", false);
    }

    /** 실패를 하나 센다. 다섯 번째면 실패 수를 0으로 돌리고 5분 잠근 뒤 RATE_LIMITED를 던진다. */
    private int recordFailure(UUID userId, int previousFailures, Instant now) {
        int failures = previousFailures + 1;
        boolean lock = failures >= MAX_FAILURES;
        jdbc.update("update app_user set parent_pin_failures=?,parent_pin_locked_until=? where id=?",
                lock ? 0 : failures, lock ? Timestamp.from(now.plus(LOCK)) : null, userId);
        if (lock) throw lockedOut();
        return failures;
    }

    private PinRow lockRow(UUID userId) {
        return jdbc.query(LOCK_SQL, (rs, n) -> new PinRow(rs.getString(1), rs.getString(2), rs.getInt(3),
                        rs.getTimestamp(4) == null ? null : rs.getTimestamp(4).toInstant()), userId)
                .stream().findFirst().orElseThrow(ParentPinService::missing);
    }

    static boolean recentlyLoggedIn(Instant authTime, Instant now) {
        return authTime != null && !authTime.isBefore(now.minus(RECENT_LOGIN)) && !authTime.isAfter(now.plusSeconds(60));
    }

    static boolean locked(Instant lockedUntil, Instant now) { return lockedUntil != null && lockedUntil.isAfter(now); }

    /** 형식이 틀린 지금 비밀번호도 틀린 것으로 센다. */
    private static boolean matches(UUID userId, String pin, String storedHash) {
        if (pin == null || !pin.matches("[0-9]{6}")) return false;
        return sameHash(pinHash(userId, pin), storedHash);
    }

    private static boolean sameHash(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.US_ASCII), b.getBytes(StandardCharsets.US_ASCII));
    }

    /** 숫자 6자리만 받는다. 같은 숫자라도 계정마다 해시가 달라지게 계정 id를 섞는다. */
    static String pinHash(UUID userId, String pin) {
        if (pin == null || !pin.matches("[0-9]{6}")) throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "비밀번호는 숫자 6자리예요.");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((userId + ":parent-pin:" + pin).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static ApiException missing() { return ApiException.contractError(ErrorCode.UNAUTHENTICATED, "로그인이 필요해요.", 401); }
    private static ApiException lockedOut() { return ApiException.contractError(ErrorCode.RATE_LIMITED, "비밀번호를 여러 번 틀렸어요. 5분 뒤에 다시 입력해 주세요."); }
}
