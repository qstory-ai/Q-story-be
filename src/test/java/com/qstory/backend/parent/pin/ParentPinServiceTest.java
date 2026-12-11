package com.qstory.backend.parent.pin;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

class ParentPinServiceTest {
    private final UUID userId = UUID.randomUUID();
    private final CurrentUser caller = new CurrentUser(userId, Role.PARENT, null, true, 0, Instant.now().minusSeconds(3600));
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final ParentPinService service = new ParentPinService(jdbc, encoder);

    private void stored(String passwordHash, String pinHash, int failures, Instant lockedUntil) {
        var row = new ParentPinService.PinRow(passwordHash, pinHash, failures, lockedUntil);
        when(jdbc.query(eq(ParentPinService.LOCK_SQL), any(RowMapper.class), eq(userId))).thenReturn(List.of(row));
    }

    private String hash(String pin) { return ParentPinService.pinHash(userId, pin); }

    private static ErrorCode code(Throwable e) { return ((ApiException) e).code(); }

    @Test void acceptsOnlySixDigitsAndSaltsWithUserId() {
        assertThat(hash("123456")).hasSize(64).isNotEqualTo("123456");
        assertThat(hash("123456")).isNotEqualTo(ParentPinService.pinHash(UUID.randomUUID(), "123456"));
        for (String bad : new String[] {null, "", "12345", "1234567", "12a456", " 123456"}) {
            assertThatThrownBy(() -> ParentPinService.pinHash(userId, bad))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                        assertThat(e.getMessage()).contains("비밀번호는 숫자 6자리예요.");
                    });
        }
    }

    @Test void readPathNeverLocksRows() throws Exception {
        // 읽기 전용 트랜잭션에서 for update를 쓰면 PostgreSQL이 거절한다(500). 모의 jdbc로는 안 잡히므로 SQL을 직접 본다.
        assertThat(ParentPinService.STATUS_SQL.toLowerCase()).doesNotContain("for update");
        Method status = ParentPinService.class.getMethod("status", CurrentUser.class);
        assertThat(status.getAnnotation(Transactional.class).readOnly()).isTrue();
        for (String name : new String[] {"set", "verify", "clear"}) {
            for (Method m : ParentPinService.class.getMethods()) {
                if (m.getName().equals(name)) assertThat(m.getAnnotation(Transactional.class).readOnly()).isFalse();
            }
        }
    }

    @Test void statusSaysOnlyWhetherAPinIsSet() {
        when(jdbc.query(eq(ParentPinService.STATUS_SQL), any(RowMapper.class), eq(userId))).thenReturn(List.of(""));
        assertThat(service.status(caller)).isEqualTo(Map.of("set", false));
        when(jdbc.query(eq(ParentPinService.STATUS_SQL), any(RowMapper.class), eq(userId))).thenReturn(List.of(hash("111111")));
        assertThat(service.status(caller)).isEqualTo(Map.of("set", true));
        verify(jdbc, never()).query(eq(ParentPinService.LOCK_SQL), any(RowMapper.class), any());
    }

    @Test void firstPinIgnoresCurrentPinAndStoresOnlyTheHash() {
        stored("bcrypt", null, 0, null);
        assertThat(service.set(caller, "135790", "999999")).isEqualTo(Map.of("set", true));
        verify(jdbc).update(contains("parent_pin_hash=?"), eq(hash("135790")), eq(userId));
    }

    @Test void badNewPinIsRejectedWithoutCountingAFailure() {
        assertThatThrownBy(() -> service.set(caller, "12ab56", null)).isInstanceOf(ApiException.class);
        verifyNoInteractions(jdbc);
    }

    @Test void changingNeedsTheCurrentPin() {
        stored("bcrypt", hash("246810"), 0, null);
        assertThat(service.set(caller, "135790", "246810")).isEqualTo(Map.of("set", true));
        verify(jdbc).update(contains("parent_pin_hash=?"), eq(hash("135790")), eq(userId));
    }

    @Test void wrongOrMissingCurrentPinCountsAsAFailure() {
        stored("bcrypt", hash("246810"), 1, null);
        for (String wrong : new String[] {"111111", null, "abc"}) {
            assertThatThrownBy(() -> service.set(caller, "135790", wrong))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                        assertThat(e.getMessage()).contains("지금 비밀번호가 맞지 않아요.");
                    });
        }
        verify(jdbc, times(3)).update(contains("parent_pin_failures=?"), eq(2), isNull(), eq(userId));
        verify(jdbc, never()).update(contains("parent_pin_hash=?"), any(), any());
    }

    @Test void wrongCurrentPinOnTheFifthTryLocks() {
        stored("bcrypt", hash("246810"), ParentPinService.MAX_FAILURES - 1, null);
        assertThatThrownBy(() -> service.set(caller, "135790", "111111"))
                .satisfies(e -> assertThat(code(e)).isEqualTo(ErrorCode.RATE_LIMITED));
    }

    @Test void lockedAccountCannotChangeEvenWithTheRightPin() {
        stored("bcrypt", hash("246810"), 0, Instant.now().plusSeconds(60));
        assertThatThrownBy(() -> service.set(caller, "135790", "246810"))
                .satisfies(e -> assertThat(code(e)).isEqualTo(ErrorCode.RATE_LIMITED));
    }

    @Test void noPinVerifiesSoTheReportOpens() {
        stored("bcrypt", null, 0, null);
        assertThat(service.verify(caller, "000000")).isEqualTo(Map.of("verified", true));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void rightPinVerifiesAndResetsFailures() {
        stored("bcrypt", hash("246810"), 2, null);
        assertThat(service.verify(caller, "246810")).isEqualTo(Map.of("verified", true));
        verify(jdbc).update(contains("parent_pin_failures=0"), eq(userId));
    }

    @Test void wrongPinCountsDownThenLocks() {
        stored("bcrypt", hash("246810"), 0, null);
        assertThat(service.verify(caller, "111111")).isEqualTo(Map.of("verified", false, "remaining", 4));
        stored("bcrypt", hash("246810"), ParentPinService.MAX_FAILURES - 1, null);
        assertThatThrownBy(() -> service.verify(caller, "111111"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.RATE_LIMITED);
                    assertThat(e.getMessage()).contains("비밀번호를 여러 번 틀렸어요. 5분 뒤에 다시 입력해 주세요.");
                });
        verify(jdbc).update(contains("parent_pin_locked_until=?"), eq(0), any(java.sql.Timestamp.class), eq(userId));
    }

    @Test void lockedPinRejectsEvenTheRightPinUntilTheLockEnds() {
        stored("bcrypt", hash("246810"), 0, Instant.now().plusSeconds(60));
        assertThatThrownBy(() -> service.verify(caller, "246810"))
                .satisfies(e -> assertThat(code(e)).isEqualTo(ErrorCode.RATE_LIMITED));
        stored("bcrypt", hash("246810"), 0, Instant.now().minusSeconds(1));
        assertThat(service.verify(caller, "246810")).isEqualTo(Map.of("verified", true));
    }

    @Test void clearingChecksTheAccountPassword() {
        stored("bcrypt", hash("246810"), 3, null);
        when(encoder.matches("right-password", "bcrypt")).thenReturn(true);
        assertThat(service.clear(caller, "right-password")).isEqualTo(Map.of("set", false));
        verify(jdbc).update(contains("parent_pin_hash=null"), eq(userId));
    }

    @Test void clearingWithTheWrongAccountPasswordFails() {
        stored("bcrypt", hash("246810"), 0, null);
        for (String wrong : new String[] {"nope", null, ""}) {
            assertThatThrownBy(() -> service.clear(caller, wrong))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                        assertThat(e.getMessage()).contains("계정 비밀번호가 맞지 않아요.");
                    });
        }
        verify(jdbc, never()).update(contains("parent_pin_hash=null"), any(Object[].class));
    }

    @Test void socialOnlyAccountsClearOnlyRightAfterLoggingIn() {
        stored(null, hash("246810"), 0, null);
        assertThatThrownBy(() -> service.clear(caller, null))
                .satisfies(e -> assertThat(code(e)).isEqualTo(ErrorCode.FORBIDDEN));
        var fresh = new CurrentUser(userId, Role.PARENT, null, true, 0, Instant.now().minusSeconds(120));
        assertThat(service.clear(fresh, null)).isEqualTo(Map.of("set", false));
        var noAuthTime = new CurrentUser(userId, Role.PARENT, null, true, 0, null);
        assertThatThrownBy(() -> service.clear(noAuthTime, null))
                .satisfies(e -> assertThat(code(e)).isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test void deletedAccountIsUnauthenticated() {
        when(jdbc.query(eq(ParentPinService.LOCK_SQL), any(RowMapper.class), eq(userId))).thenReturn(List.of());
        assertThatThrownBy(() -> service.verify(caller, "123456"))
                .satisfies(e -> assertThat(code(e)).isEqualTo(ErrorCode.UNAUTHENTICATED));
    }
}
