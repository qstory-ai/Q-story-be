package com.qstory.backend.trial;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class TrialGuardianCodeServiceTest {
    private final String token = "a".repeat(64);
    private final UUID id = UUID.randomUUID();
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TrialGuardianCodeService service = new TrialGuardianCodeService(jdbc);

    private void stored(String codeHash, int failures, Instant lockedUntil) {
        var trial = new TrialSessionService.Trial(id, UUID.randomUUID(), "SLEEP", null, TrialSessionService.tokenHash(token), "{}", 0);
        var row = new TrialGuardianCodeService.CodeRow(trial, codeHash, failures, lockedUntil);
        when(jdbc.query(anyString(), any(RowMapper.class), eq(id))).thenReturn(List.of(row));
    }

    @Test void acceptsOnlySixDigitsAndSaltsWithTrialId() {
        assertThat(TrialGuardianCodeService.codeHash(id, "123456")).hasSize(64).isNotEqualTo("123456");
        assertThat(TrialGuardianCodeService.codeHash(id, "123456")).isNotEqualTo(TrialGuardianCodeService.codeHash(UUID.randomUUID(), "123456"));
        for (String bad : new String[] {null, "", "12345", "1234567", "12a456", " 123456"}) {
            assertThatThrownBy(() -> TrialGuardianCodeService.codeHash(id, bad)).isInstanceOf(ApiException.class);
        }
    }

    @Test void statusNeedsTheTrialToken() {
        stored(null, 0, null);
        assertThat(service.status(id, token, null)).isEqualTo(Map.of("required", false));
        assertThatThrownBy(() -> service.status(id, "b".repeat(64), null)).isInstanceOf(ApiException.class);
    }

    @Test void statusReadsWithoutRowLockBecauseItRunsReadOnly() {
        stored(TrialGuardianCodeService.codeHash(id, "246810"), 0, null);
        assertThat(service.status(id, token, null)).isEqualTo(Map.of("required", true));
        verify(jdbc).query(argThat((String sql) -> !sql.contains("for update")), any(RowMapper.class), eq(id));
    }

    @Test void verifyLocksTheRowWhileCountingFailures() {
        stored(TrialGuardianCodeService.codeHash(id, "246810"), 0, null);
        service.verify(id, token, "111111", null);
        verify(jdbc).query(argThat((String sql) -> sql.endsWith("for update")), any(RowMapper.class), eq(id));
    }

    @Test void trialWithoutCodeVerifiesSoTheOldFlowKeepsWorking() {
        stored(null, 0, null);
        assertThat(service.verify(id, token, "000000", null)).isEqualTo(Map.of("verified", true));
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test void rightCodeVerifiesAndResetsFailures() {
        stored(TrialGuardianCodeService.codeHash(id, "246810"), 2, null);
        assertThat(service.verify(id, token, "246810", null)).isEqualTo(Map.of("verified", true));
        verify(jdbc).update(contains("guardian_code_failures=0"), eq(id));
    }

    @Test void wrongCodeCountsDownThenLocks() {
        stored(TrialGuardianCodeService.codeHash(id, "246810"), 0, null);
        assertThat(service.verify(id, token, "111111", null)).isEqualTo(Map.of("verified", false, "remaining", 4));
        stored(TrialGuardianCodeService.codeHash(id, "246810"), TrialGuardianCodeService.MAX_FAILURES - 1, null);
        assertThatThrownBy(() -> service.verify(id, token, "111111", null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.RATE_LIMITED));
    }

    @Test void lockedTrialRejectsEvenTheRightCode() {
        stored(TrialGuardianCodeService.codeHash(id, "246810"), 0, Instant.now().plusSeconds(60));
        assertThatThrownBy(() -> service.verify(id, token, "246810", null)).isInstanceOf(ApiException.class);
        assertThat(TrialGuardianCodeService.locked(Instant.now().minusSeconds(1), Instant.now())).isFalse();
    }

    @Test void settingStoresOnlyTheHash() {
        stored(null, 0, null);
        assertThat(service.set(id, token, "135790", null)).isEqualTo(Map.of("required", true));
        verify(jdbc).update(contains("guardian_code_hash=?"), eq(TrialGuardianCodeService.codeHash(id, "135790")), eq(id));
        assertThatThrownBy(() -> service.set(id, token, "abc", null)).isInstanceOf(ApiException.class);
    }
}
