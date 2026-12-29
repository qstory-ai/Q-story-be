package com.qstory.backend.adminmail;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class WinterPurchaseGuideSchedulerTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final LocalDate DAY = LocalDate.of(2027, 1, 4);
    private final SystemMailAdminService service = mock(SystemMailAdminService.class);

    private static Clock at(String isoInstant) {
        return Clock.fixed(Instant.parse(isoInstant), SEOUL);
    }

    @Test
    void sendsOnTheDayInSeoulTime() {
        // 1월 4일 오전 9시(한국) = 1월 4일 00:00 UTC
        new WinterPurchaseGuideScheduler(service, true, DAY, at("2027-01-04T00:00:00Z")).run();
        verify(service).sendGuideAutomatically();
    }

    @Test
    void doesNothingOnOtherDays() {
        new WinterPurchaseGuideScheduler(service, true, DAY, at("2027-01-03T00:00:00Z")).run();
        new WinterPurchaseGuideScheduler(service, true, DAY, at("2028-01-04T00:00:00Z")).run();
        verifyNoInteractions(service);
    }

    @Test
    void doesNothingWhenOff() {
        new WinterPurchaseGuideScheduler(service, false, DAY, at("2027-01-04T00:00:00Z")).run();
        verifyNoInteractions(service);
    }

    @Test
    void failureIsSwallowedSoTheNextTickRetries() {
        when(service.sendGuideAutomatically()).thenThrow(new IllegalStateException("보내는 중인 메일이 있어요"));
        new WinterPurchaseGuideScheduler(service, true, DAY, at("2027-01-04T00:10:00Z")).run();
        verify(service).sendGuideAutomatically();
    }
}
