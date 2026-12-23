package com.qstory.backend.identity.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qstory.backend.entitlement.service.EntitlementService;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.dto.UserSummary;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.org.SubscriptionStatus;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 전체 무료 개방 여부(freeAccess)가 사용자 요약에 실려 화면이 가격·결제 안내를 숨길 수 있다. */
class UserSummaryFactoryTest {

    private final EntitlementService entitlementService = mock(EntitlementService.class);
    private final ConsentService consentService = mock(ConsentService.class);
    private final UserSummaryFactory factory = new UserSummaryFactory(entitlementService, consentService);
    private final AppUser parent = AppUser.builder().id(UUID.randomUUID()).role(Role.PARENT)
            .subscriptionStatus(SubscriptionStatus.NONE).build();

    @Test
    void carriesFreeAccessSwitch() {
        when(consentService.pendingConsents(parent)).thenReturn(List.of());
        when(entitlementService.hasAccess(parent)).thenReturn(true);
        when(entitlementService.freeAccess()).thenReturn(true);
        UserSummary summary = factory.of(parent);
        assertEquals(true, summary.freeAccess());
        assertEquals(true, summary.grantsAccess());
        assertEquals("NONE", summary.subscriptionStatus());
    }

    @Test
    void reportsPaidModeWhenSwitchIsOff() {
        when(consentService.pendingConsents(parent)).thenReturn(List.of());
        when(entitlementService.freeAccess()).thenReturn(false);
        assertEquals(false, factory.of(parent).freeAccess());
    }

    @Test
    void carriesJoinedAt() {
        java.time.Instant joined = java.time.Instant.parse("2026-12-23T01:00:00Z");
        parent.setCreatedAt(joined);
        when(consentService.pendingConsents(parent)).thenReturn(List.of());
        assertEquals(joined, factory.of(parent).joinedAt());
    }
}
