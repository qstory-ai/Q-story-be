package com.qstory.backend.trial;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.security.CurrentUser;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 무료 체험 보호자 코드(시안 TR-05). 체험 시작 때 보호자가 6자리 숫자를 정하고,
 * 아이가 활동을 마친 뒤 리포트로 넘어갈 때 그 숫자를 다시 확인한다.
 * 체험 토큰을 가진 기기만 정하고 확인할 수 있다. 코드는 체험 id를 섞은 해시로만 둔다.
 */
@Service
public class TrialGuardianCodeService {
    static final int MAX_FAILURES = 5;
    static final Duration LOCK = Duration.ofMinutes(5);
    static final String SELECT_ROW = "select id,beta_session_id,story_id,user_id,token_hash,reading::text,reading_revision,guardian_code_hash,guardian_code_failures,guardian_code_locked_until from trial_session where id=?";
    private final JdbcTemplate jdbc;

    public TrialGuardianCodeService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    record CodeRow(TrialSessionService.Trial trial, String codeHash, int failures, Instant lockedUntil) {}

    /** 코드를 정하거나 바꾼다. 실패 횟수와 잠금도 처음으로 돌린다. */
    @Transactional
    public Map<String, Object> set(UUID id, String token, String code, CurrentUser caller) {
        CodeRow row = require(id, token, caller);
        jdbc.update("update trial_session set guardian_code_hash=?,guardian_code_failures=0,guardian_code_locked_until=null,updated_at=now() where id=?",
                codeHash(row.trial().id(), code), id);
        return Map.of("required", true);
    }

    /**
     * 이 체험에 코드가 정해져 있는지. 코드 값은 돌려주지 않는다.
     * 읽기 전용 트랜잭션이라 행을 잠그지 않고 읽는다. PostgreSQL은 읽기 전용 트랜잭션의 FOR UPDATE를 거절한다(12-11 500).
     */
    @Transactional(readOnly = true)
    public Map<String, Object> status(UUID id, String token, CurrentUser caller) {
        return Map.of("required", require(id, token, caller, false).codeHash() != null);
    }

    /** 코드를 확인한다. 틀리면 남은 횟수를 알려 주고, 다섯 번 틀리면 5분 동안 막는다. */
    @Transactional(noRollbackFor = ApiException.class)
    public Map<String, Object> verify(UUID id, String token, String code, CurrentUser caller) {
        CodeRow row = require(id, token, caller);
        // 코드를 정하지 않은 체험은 예전처럼 바로 리포트로 간다.
        if (row.codeHash() == null) return Map.of("verified", true);
        Instant now = Instant.now();
        if (locked(row.lockedUntil(), now)) throw lockedOut();
        String candidate = codeHash(row.trial().id(), code);
        if (MessageDigest.isEqual(candidate.getBytes(StandardCharsets.US_ASCII), row.codeHash().getBytes(StandardCharsets.US_ASCII))) {
            jdbc.update("update trial_session set guardian_code_failures=0,guardian_code_locked_until=null where id=?", id);
            return Map.of("verified", true);
        }
        int failures = row.failures() + 1;
        boolean lock = failures >= MAX_FAILURES;
        jdbc.update("update trial_session set guardian_code_failures=?,guardian_code_locked_until=? where id=?",
                lock ? 0 : failures, lock ? java.sql.Timestamp.from(now.plus(LOCK)) : null, id);
        if (lock) throw lockedOut();
        return Map.of("verified", false, "remaining", MAX_FAILURES - failures);
    }

    private CodeRow require(UUID id, String token, CurrentUser caller) { return require(id, token, caller, true); }

    /** lock: 코드를 바꾸거나 실패 횟수를 세는 쪽만 행을 잠근다. */
    private CodeRow require(UUID id, String token, CurrentUser caller, boolean lock) {
        CodeRow row = jdbc.query(SELECT_ROW + (lock ? " for update" : ""),
                (rs, n) -> new CodeRow(
                        new TrialSessionService.Trial(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6), rs.getLong(7)),
                        rs.getString(8), rs.getInt(9), rs.getTimestamp(10) == null ? null : rs.getTimestamp(10).toInstant()), id)
                .stream().findFirst().orElseThrow(TrialGuardianCodeService::missing);
        TrialSessionService.authorize(row.trial(), token, caller);
        return row;
    }

    static boolean locked(Instant lockedUntil, Instant now) { return lockedUntil != null && lockedUntil.isAfter(now); }

    /** 6자리 숫자만 받는다. 같은 숫자라도 체험마다 해시가 달라지게 체험 id를 섞는다. */
    static String codeHash(UUID trialId, String code) {
        if (code == null || !code.matches("[0-9]{6}")) throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "보호자 코드는 숫자 6자리예요.");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((trialId + ":guardian:" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static ApiException missing() { return ApiException.contractError(ErrorCode.NOT_FOUND, "체험 기록을 찾을 수 없어요.", 404); }
    private static ApiException lockedOut() { return ApiException.contractError(ErrorCode.RATE_LIMITED, "코드를 여러 번 틀렸어요. 5분 뒤에 다시 입력해 주세요."); }
}
