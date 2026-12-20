package com.qstory.backend.adminrecords;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.qstory.backend.adminrecords.AdminRecordsRepository.Table;
import com.qstory.backend.adminrecords.AdminRecordsService.Kind;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.service.QaAccessService;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AdminRecordsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T03:00:00Z");

    private final QaAccessService access = mock(QaAccessService.class);
    private final AdminRecordsRepository repository = mock(AdminRecordsRepository.class);
    private final AdminRecordsService service = new AdminRecordsService(access, repository, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void nonManagerCannotRead() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "no", 403));
        assertThatThrownBy(() -> service.list(Kind.SIGNUPS, null, false, false)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.sessionTurns("ABCDEF")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.sessionJourney("ABCDEF")).isInstanceOf(ApiException.class);
        verifyNoInteractions(repository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void listUsesDaysAndFilters() {
        when(repository.query(anyString(), any())).thenReturn(new Table(List.of("이름"), List.of(), false));
        service.list(Kind.SIGNUPS, 7, true, false);
        ArgumentCaptor<Map<String, ?>> params = ArgumentCaptor.forClass(Map.class);
        verify(repository).query(eq(AdminRecordsService.sql(Kind.SIGNUPS)), params.capture());
        assertThat(params.getValue().get("from")).isEqualTo(OffsetDateTime.parse("2026-12-13T03:00:00Z"));
        assertThat(params.getValue().get("allContacts")).isEqualTo(true);
        assertThat(params.getValue().get("includeTest")).isEqualTo(false);
    }

    @Test
    void daysOutsideRangeAreRejected() {
        assertThatThrownBy(() -> service.list(Kind.SURVEYS, 0, false, false)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.list(Kind.SURVEYS, 366, false, false)).isInstanceOf(ApiException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void sessionCodeIsValidatedAndUppercased() {
        when(repository.query(anyString(), any())).thenReturn(new Table(List.of(), List.of(), false));
        service.sessionTurns(" 3fa2c1 ");
        verify(repository).query(anyString(), eq(Map.of("code", "3FA2C1")));
        assertThatThrownBy(() -> service.sessionJourney("3FA2C1' or '1'='1")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.sessionTurns("")).isInstanceOf(ApiException.class);
    }

    @Test
    void everyKindHasQueryReadingGrafanaViews() {
        for (Kind kind : Kind.values()) assertThat(AdminRecordsService.sql(kind)).contains("from grafana.");
    }
}
