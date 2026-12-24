package com.qstory.backend.entitlement.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.config.BetaProperties;
import com.qstory.backend.identity.QaAccessStatus;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.org.repository.OrganizationRepository;
import com.qstory.backend.org.tutor.repository.OrganizationTutorRepository;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 공개일 전에는 이용권이 있어도 막히고, 운영 계정과 승인된 QA 계정만 미리 본다. 공개 시각이 되면 바로 열린다. */
class StoryOpensAtTest {

    private static final Instant OPENS = Instant.parse("2027-01-03T15:00:00Z"); // 1월 4일 0시(KST)

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final StoryManifest story = mock(StoryManifest.class);
    private final UUID userId = UUID.randomUUID();

    StoryOpensAtTest() {
        when(story.storyId()).thenReturn("SN");
        when(story.requiresEntitlement()).thenReturn(true);
        when(story.opensAt()).thenReturn(OPENS);
    }

    private EntitlementService at(Instant now, boolean freeAccess) {
        return new EntitlementService(
                mock(OrganizationRepository.class), users, mock(TutorStudentRepository.class),
                mock(OrganizationTutorRepository.class), new BetaProperties(false, freeAccess),
                mock(StoryCompletionRepository.class), Clock.fixed(now, ZoneOffset.UTC));
    }

    private void givenUser(QaAccessStatus qa) {
        when(users.findById(any())).thenReturn(Optional.of(
                AppUser.builder().id(userId).role(Role.PARENT).qaAccessStatus(qa).build()));
    }

    @Test
    void blockedBeforeOpeningEvenWithFreeAccessAndSaysTheDayInKorea() {
        givenUser(null);
        ApiException error = assertThrows(ApiException.class, () -> at(OPENS.minusSeconds(1), true)
                .assertAccessible(story, new CurrentUser(userId, Role.PARENT, null)));
        assertEquals(ErrorCode.STORY_NOT_YET_OPEN, error.code());
        assertEquals(403, error.statusCode());
        assertEquals("1월 4일에 열려요.", error.safeDetail());
    }

    @Test
    void anonymousCallerBeforeOpeningGetsNotYetOpen() {
        ApiException error = assertThrows(ApiException.class,
                () -> at(OPENS.minusSeconds(60), true).assertAccessible(story, null));
        assertEquals(ErrorCode.STORY_NOT_YET_OPEN, error.code());
    }

    @Test
    void opensExactlyAtTheOpeningInstantThenFallsBackToTheEntitlementRules() {
        givenUser(null);
        CurrentUser parent = new CurrentUser(userId, Role.PARENT, null);
        assertDoesNotThrow(() -> at(OPENS, true).assertAccessible(story, parent));
        ApiException noPass = assertThrows(ApiException.class, () -> at(OPENS, false).assertAccessible(story, parent));
        assertEquals(ErrorCode.ENTITLEMENT_REQUIRED, noPass.code());
    }

    @Test
    void staffAndApprovedQaCanPreviewBeforeOpening() {
        givenUser(QaAccessStatus.APPROVED);
        assertDoesNotThrow(() -> at(OPENS.minusSeconds(3600), false)
                .assertAccessible(story, new CurrentUser(userId, Role.QA, null)));
        givenUser(null);
        assertDoesNotThrow(() -> at(OPENS.minusSeconds(3600), true)
                .assertAccessible(story, new CurrentUser(userId, Role.STAFF, null)));
    }

    @Test
    void staffOpensLockedStoryWithoutAPass() {
        givenUser(null);
        assertDoesNotThrow(() -> at(OPENS.minusSeconds(3600), false)
                .assertAccessible(story, new CurrentUser(userId, Role.STAFF, null)));
        assertDoesNotThrow(() -> at(OPENS, false)
                .assertAccessible(story, new CurrentUser(userId, Role.STAFF, null)));
    }

    @Test
    void storyWithoutOpeningDateIsUnaffected() {
        when(story.opensAt()).thenReturn(null);
        when(story.requiresEntitlement()).thenReturn(false);
        assertDoesNotThrow(() -> at(OPENS.minusSeconds(3600), false).assertAccessible(story, null));
    }
}
