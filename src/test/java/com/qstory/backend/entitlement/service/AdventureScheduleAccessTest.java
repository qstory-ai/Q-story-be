package com.qstory.backend.entitlement.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.config.BetaProperties;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.org.repository.OrganizationRepository;
import com.qstory.backend.org.tutor.repository.OrganizationTutorRepository;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import com.qstory.backend.winterorder.WinterAdventureService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * 모험대 이용권이 열린 보호자는 공통 공개일·이용권 대신 가정별 일정으로 이야기를 연다.
 * 이용권이 없는 계정은 원래 규칙(공통 공개일, 이용권)을 그대로 따른다.
 */
class AdventureScheduleAccessTest {

    /** 공통 공개일은 아주 뒤로 잡아 둔다. 모험대 이용권이 없으면 못 연다. */
    private static final Instant COMMON_OPENS = Instant.parse("2027-03-01T00:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 20);

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final WinterAdventureService adventure = mock(WinterAdventureService.class);
    private final StoryManifest week1 = story("SN");
    private final StoryManifest week2 = story("W2");
    private final UUID userId = UUID.randomUUID();
    private final CurrentUser parent = new CurrentUser(userId, Role.PARENT, null);

    AdventureScheduleAccessTest() {
        when(users.findById(any())).thenReturn(Optional.of(AppUser.builder().id(userId).role(Role.PARENT).build()));
        when(adventure.isAdventureStory("SN")).thenReturn(true);
        when(adventure.isAdventureStory("W2")).thenReturn(true);
        when(adventure.today()).thenReturn(TODAY);
    }

    private static StoryManifest story(String id) {
        StoryManifest story = mock(StoryManifest.class);
        when(story.storyId()).thenReturn(id);
        when(story.requiresEntitlement()).thenReturn(true);
        when(story.opensAt()).thenReturn(COMMON_OPENS);
        return story;
    }

    private EntitlementService service() {
        return service(false);
    }

    private EntitlementService service(boolean openAccessAll) {
        EntitlementService service = new EntitlementService(
                mock(OrganizationRepository.class), users, mock(TutorStudentRepository.class),
                mock(OrganizationTutorRepository.class), new BetaProperties(false, openAccessAll),
                mock(StoryCompletionRepository.class), Clock.fixed(Instant.parse("2027-01-20T03:00:00Z"), ZoneOffset.UTC));
        service.setAdventure(adventure);
        return service;
    }

    @Test
    void purchaserOpensThisWeeksStoryBeforeTheCommonDateWithoutASubscription() {
        when(adventure.storyOpens(userId)).thenReturn(Map.of("SN", TODAY, "W2", TODAY.plusDays(7)));
        assertDoesNotThrow(() -> service().assertAccessible(week1, parent));
    }

    @Test
    void nextWeeksStoryIsClosedUntilItsFirstDayAndSaysTheDay() {
        when(adventure.storyOpens(userId)).thenReturn(Map.of("SN", TODAY, "W2", TODAY.plusDays(7)));
        ApiException error = assertThrows(ApiException.class, () -> service().assertAccessible(week2, parent));
        assertEquals(ErrorCode.STORY_NOT_YET_OPEN, error.code());
        assertEquals("1월 27일에 열려요.", error.safeDetail());
    }

    @Test
    void withoutAPassTheAdventureStoryNeedsThePass() {
        when(adventure.storyOpens(userId)).thenReturn(Map.of());
        ApiException error = assertThrows(ApiException.class, () -> service().assertAccessible(week1, parent));
        assertEquals(ErrorCode.ENTITLEMENT_REQUIRED, error.code());
    }

    @Test
    void freeOpenAccessDoesNotOpenAdventureStoriesWithoutAPass() {
        when(adventure.storyOpens(userId)).thenReturn(Map.of());
        StoryManifest opened = story("SN");
        when(opened.opensAt()).thenReturn(Instant.parse("2027-01-01T00:00:00Z"));
        EntitlementService service = service(true);
        ApiException error = assertThrows(ApiException.class, () -> service.assertAccessible(opened, parent));
        assertEquals(ErrorCode.ENTITLEMENT_REQUIRED, error.code());
        assertThrows(ApiException.class, () -> service.assertAccessible(opened, null));
        assertThrows(ApiException.class, () -> service.assertAccessible(opened, new CurrentUser(userId, Role.TUTOR, null)));
        assertTrue(service.adventureLocked("SN", parent));
    }

    @Test
    void freeOpenAccessStillOpensOtherStories() {
        when(adventure.storyOpens(userId)).thenReturn(Map.of());
        StoryManifest free = story("HG");
        when(free.opensAt()).thenReturn(null);
        EntitlementService service = service(true);
        assertDoesNotThrow(() -> service.assertAccessible(free, parent));
        assertTrue(!service.adventureLocked("HG", parent));
    }

    @Test
    void staffAndApprovedQaPreviewAdventureStoriesWithoutAPass() {
        when(adventure.storyOpens(any())).thenReturn(Map.of());
        assertDoesNotThrow(() -> service().assertAccessible(week1, new CurrentUser(UUID.randomUUID(), Role.STAFF, null)));
        when(users.findById(any())).thenReturn(Optional.of(AppUser.builder().id(userId).role(Role.PARENT)
                .qaAccessStatus(com.qstory.backend.identity.QaAccessStatus.APPROVED).build()));
        assertDoesNotThrow(() -> service().assertAccessible(week1, parent));
        assertTrue(!service().adventureLocked("SN", parent));
    }

    @Test
    void purchaserIsNotMarkedLocked() {
        when(adventure.storyOpens(userId)).thenReturn(Map.of("SN", TODAY, "W2", TODAY.plusDays(7)));
        assertTrue(!service().adventureLocked("W2", parent), "다음 주 이야기는 잠금이 아니라 공개일로 보여 준다");
    }

    @Test
    void catalogGetsTheFamilyDateOnlyForPurchasers() {
        when(adventure.storyOpens(userId)).thenReturn(Map.of("SN", TODAY, "W2", TODAY.plusDays(7)));
        EntitlementService service = service();
        Map<String, LocalDate> opens = service.adventureOpens(parent);
        assertNull(service.adventureOpensAt(opens.get("SN")), "오늘 열린 이야기는 opensAt이 비어야 서재가 잠그지 않는다");
        assertEquals(Instant.parse("2027-01-26T15:00:00Z"), service.adventureOpensAt(opens.get("W2")));
        assertTrue(service.adventureOpens(new CurrentUser(userId, Role.TUTOR, null)).isEmpty());
        assertTrue(service.adventureOpens(null).isEmpty());
    }
}
