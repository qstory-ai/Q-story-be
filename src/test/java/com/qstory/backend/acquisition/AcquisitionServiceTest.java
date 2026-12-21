package com.qstory.backend.acquisition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

import com.qstory.backend.acquisition.AcquisitionService.Input;
import com.qstory.backend.acquisition.AcquisitionService.Utm;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AcquisitionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T03:00:00Z");
    private static final UUID USER = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String SESSION = "22222222-2222-4222-8222-222222222222";

    private final AcquisitionRepository repository = mock(AcquisitionRepository.class);
    private final AcquisitionService service = new AcquisitionService(repository, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void keepsTheFirstRecord() {
        when(repository.exists(USER)).thenReturn(true);
        service.record(USER, new Input(SESSION, "momcafe", null, null, null, null));
        verify(repository, never()).insertIfAbsent(any(), any(), any(), any(), any());
    }

    @Test
    void storesCleanedUtmFromTheApp() {
        service.record(USER, new Input(SESSION, " MomCafe ", "post", "winter<script>", "a".repeat(120), "2026-12-20T01:00:00Z"));
        verify(repository).insertIfAbsent(eq(USER), eq(UUID.fromString(SESSION)),
                eq(new Utm("momcafe", "post", "winterscript", "a".repeat(80))),
                eq(Instant.parse("2026-12-20T01:00:00Z")), eq(NOW));
        verify(repository, never()).sessionUtm(any());
    }

    @Test
    void fallsBackToTheLandingSession() {
        when(repository.sessionUtm(UUID.fromString(SESSION))).thenReturn(new Utm("ig", "social", "launch", null));
        service.record(USER, new Input(SESSION, null, null, null, null, null));
        verify(repository).insertIfAbsent(eq(USER), eq(UUID.fromString(SESSION)), eq(new Utm("ig", "social", "launch", null)), isNull(), eq(NOW));
    }

    @Test
    void recordsDirectVisitWhenNothingIsKnown() {
        service.record(USER, null);
        verify(repository).insertIfAbsent(eq(USER), isNull(), eq(Utm.EMPTY), isNull(), eq(NOW));

        reset(repository);
        // source 없이 medium만 있으면 출처를 알 수 없다. 이상한 세션 id와 미래 시각은 버린다.
        service.record(USER, new Input("not-a-uuid", null, "post", null, null, "2027-12-01T00:00:00Z"));
        verify(repository).insertIfAbsent(eq(USER), isNull(), eq(Utm.EMPTY), isNull(), eq(NOW));
    }

    @Test
    void cleanDropsEmptyValues() {
        assertThat(AcquisitionService.clean("  ")).isNull();
        assertThat(AcquisitionService.clean("<>")).isNull();
        assertThat(AcquisitionService.clean("맘카페_12월")).isEqualTo("맘카페_12월");
    }
}
