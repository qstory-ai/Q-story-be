package com.qstory.backend.adminsubscription;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.qstory.backend.adminsubscription.SubscriptionAdminService.Change;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.org.SubscriptionStatus;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.org.repository.OrganizationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SubscriptionAdminServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-19T03:00:00Z");

    private final QaAccessService access = mock(QaAccessService.class);
    private final SubscriptionAdminRepository repository = mock(SubscriptionAdminRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final OrganizationRepository organizations = mock(OrganizationRepository.class);
    private final SubscriptionAdminService service = new SubscriptionAdminService(
            access, repository, users, organizations, Clock.fixed(NOW, ZoneOffset.UTC));
    private final AppUser manager = AppUser.builder().id(UUID.randomUUID()).role(Role.STAFF).displayName("운영").build();

    @BeforeEach
    void manager() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.find(any(), any())).thenAnswer(inv -> Optional.of(new SubscriptionAdminRepository.Row(
                inv.getArgument(0), inv.getArgument(1), "이름", "", "ACTIVE", NOW.plus(Duration.ofDays(30)), null, NOW, false)));
    }

    @Test
    void nonManagerCannotChange() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "no", 403));
        assertThatThrownBy(() -> service.change(SubscriptionTarget.PERSONAL, UUID.randomUUID(),
                new Change(SubscriptionAction.GRANT, 30, null, "파일럿", null))).isInstanceOf(ApiException.class);
        verifyNoInteractions(users, organizations);
        verify(repository, never()).insertLog(any());
    }

    @Test
    void grantStartsTodayAndLogs() {
        AppUser parent = parent(SubscriptionStatus.NONE, null);
        service.change(SubscriptionTarget.PERSONAL, parent.getId(), new Change(SubscriptionAction.GRANT, 30, null, " 파일럿 ", null));

        assertThat(parent.getSubscriptionStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(parent.getSubscriptionExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(30)));
        assertThat(parent.getSubscriptionUpdatedAt()).isEqualTo(NOW);
        var log = ArgumentCaptor.forClass(SubscriptionAdminRepository.NewLog.class);
        verify(repository).insertLog(log.capture());
        assertThat(log.getValue().action()).isEqualTo("GRANT");
        assertThat(log.getValue().beforeStatus()).isEqualTo("NONE");
        assertThat(log.getValue().afterStatus()).isEqualTo("ACTIVE");
        assertThat(log.getValue().reason()).isEqualTo("파일럿");
        assertThat(log.getValue().actorId()).isEqualTo(manager.getId());
    }

    @Test
    void grantRefusedWhileActive() {
        Instant expires = NOW.plus(Duration.ofDays(3));
        AppUser parent = parent(SubscriptionStatus.ACTIVE, expires);
        assertThatThrownBy(() -> service.change(SubscriptionTarget.PERSONAL, parent.getId(),
                new Change(SubscriptionAction.GRANT, 30, null, "사유", expires)))
                .isInstanceOf(ApiException.class).hasMessageContaining("연장");
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void grantAllowedAfterExpiryEvenIfStatusSaysActive() {
        Instant expired = NOW.minus(Duration.ofDays(1));
        AppUser parent = parent(SubscriptionStatus.ACTIVE, expired);
        service.change(SubscriptionTarget.PERSONAL, parent.getId(), new Change(SubscriptionAction.GRANT, 7, null, "사유", expired));
        assertThat(parent.getSubscriptionExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
    }

    @Test
    void extendAddsToCurrentExpiry() {
        Instant expires = NOW.plus(Duration.ofDays(10));
        AppUser parent = parent(SubscriptionStatus.ACTIVE, expires);
        service.change(SubscriptionTarget.PERSONAL, parent.getId(), new Change(SubscriptionAction.EXTEND, 30, null, "사유", expires));
        assertThat(parent.getSubscriptionExpiresAt()).isEqualTo(expires.plus(Duration.ofDays(30)));
    }

    @Test
    void extendRefusedWhenNotActive() {
        AppUser parent = parent(SubscriptionStatus.NONE, null);
        assertThatThrownBy(() -> service.change(SubscriptionTarget.PERSONAL, parent.getId(),
                new Change(SubscriptionAction.EXTEND, 30, null, "사유", null)))
                .isInstanceOf(ApiException.class).hasMessageContaining("새로 주기");
    }

    @Test
    void terminateEndsNowAndKeepsSeats() {
        Instant expires = NOW.plus(Duration.ofDays(10));
        Organization org = organization(SubscriptionStatus.ACTIVE, expires, 20);
        service.change(SubscriptionTarget.ORGANIZATION, org.getId(), new Change(SubscriptionAction.TERMINATE, null, null, "환불", expires));
        assertThat(org.getSubscriptionStatus()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(org.getSubscriptionExpiresAt()).isEqualTo(NOW);
        assertThat(org.getSubscriptionSeats()).isEqualTo(20);
        assertThat(org.getSubscriptionStatus().grantsAccessAt(org.getSubscriptionExpiresAt(), NOW)).isFalse();
    }

    @Test
    void organizationGrantSetsSeatsAndExtendKeepsThemUnlessGiven() {
        Organization org = organization(SubscriptionStatus.NONE, null, null);
        service.change(SubscriptionTarget.ORGANIZATION, org.getId(), new Change(SubscriptionAction.GRANT, 30, 15, "파일럿", null));
        assertThat(org.getSubscriptionSeats()).isEqualTo(15);

        Instant expires = org.getSubscriptionExpiresAt();
        service.change(SubscriptionTarget.ORGANIZATION, org.getId(), new Change(SubscriptionAction.EXTEND, 10, null, "연장", expires));
        assertThat(org.getSubscriptionSeats()).isEqualTo(15);
        assertThat(org.getSubscriptionExpiresAt()).isEqualTo(expires.plus(Duration.ofDays(10)));
    }

    @Test
    void staleExpectedExpiryIsConflict() {
        AppUser parent = parent(SubscriptionStatus.ACTIVE, NOW.plus(Duration.ofDays(5)));
        assertThatThrownBy(() -> service.change(SubscriptionTarget.PERSONAL, parent.getId(),
                new Change(SubscriptionAction.EXTEND, 30, null, "사유", NOW.plus(Duration.ofDays(4)))))
                .isInstanceOf(ApiException.class).hasMessageContaining("새로고침");
        verify(repository, never()).insertLog(any());
    }

    @Test
    void directorAccountCannotGetPersonalPass() {
        AppUser director = AppUser.builder().id(UUID.randomUUID()).role(Role.DIRECTOR).build();
        when(users.lockActiveById(director.getId())).thenReturn(Optional.of(director));
        assertThatThrownBy(() -> service.change(SubscriptionTarget.PERSONAL, director.getId(),
                new Change(SubscriptionAction.GRANT, 30, null, "사유", null))).isInstanceOf(ApiException.class);
    }

    @Test
    void validatesReasonDaysAndSeats() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> service.change(SubscriptionTarget.PERSONAL, id, new Change(SubscriptionAction.GRANT, 30, null, "  ", null)))
                .hasMessageContaining("사유");
        assertThatThrownBy(() -> service.change(SubscriptionTarget.PERSONAL, id, new Change(SubscriptionAction.GRANT, 0, null, "a", null)))
                .hasMessageContaining("기간");
        assertThatThrownBy(() -> service.change(SubscriptionTarget.PERSONAL, id, new Change(SubscriptionAction.GRANT, 367, null, "a", null)))
                .hasMessageContaining("기간");
        assertThatThrownBy(() -> service.change(SubscriptionTarget.ORGANIZATION, id, new Change(SubscriptionAction.GRANT, 30, 0, "a", null)))
                .hasMessageContaining("인원");
        assertThatThrownBy(() -> service.change(SubscriptionTarget.ORGANIZATION, id, new Change(SubscriptionAction.TERMINATE, 3, null, "a", null)))
                .hasMessageContaining("끝내기");
        verifyNoInteractions(users, organizations);
    }

    @Test
    void searchMarksEffectiveStatusAndPages() {
        List<SubscriptionAdminRepository.Row> rows = new ArrayList<>();
        rows.add(new SubscriptionAdminRepository.Row(SubscriptionTarget.PERSONAL, UUID.randomUUID(), "만료", "", "ACTIVE",
                NOW.minus(Duration.ofDays(1)), null, NOW, false));
        for (int i = 0; i < SubscriptionAdminRepository.PAGE_SIZE; i++) {
            rows.add(new SubscriptionAdminRepository.Row(SubscriptionTarget.PERSONAL, UUID.randomUUID(), "n" + i, "", "NONE",
                    null, null, null, false));
        }
        when(repository.search(SubscriptionTarget.PERSONAL, "김", 0)).thenReturn(rows);

        var page = service.search(SubscriptionTarget.PERSONAL, "김", 0);

        assertThat(page.hasNext()).isTrue();
        assertThat(page.items()).hasSize(SubscriptionAdminRepository.PAGE_SIZE);
        assertThat(page.items().get(0).status()).isEqualTo(SubscriptionStatus.EXPIRED);
        assertThat(page.items().get(0).active()).isFalse();
    }

    @Test
    void escapesLikeWildcards() {
        assertThat(SubscriptionAdminRepository.escapeLike("50%_a\\b")).isEqualTo("50\\%\\_a\\\\b");
    }

    private AppUser parent(SubscriptionStatus status, Instant expiresAt) {
        AppUser user = AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT)
                .subscriptionStatus(status).subscriptionExpiresAt(expiresAt).build();
        when(users.lockActiveById(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    private Organization organization(SubscriptionStatus status, Instant expiresAt, Integer seats) {
        Organization org = Organization.builder().id(UUID.randomUUID()).name("기관")
                .subscriptionStatus(status).subscriptionExpiresAt(expiresAt).subscriptionSeats(seats).build();
        when(organizations.lockById(org.getId())).thenReturn(Optional.of(org));
        return org;
    }
}
