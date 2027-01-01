package com.qstory.backend.parent.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.service.ConsentService;
import com.qstory.backend.parent.notification.dto.UpdateNotificationSettingsRequest;
import com.qstory.backend.parent.notification.entity.NotificationSettings;
import com.qstory.backend.parent.notification.repository.NotificationSettingsRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationSettingsServiceTest {

    private final NotificationSettingsRepository repository = mock(NotificationSettingsRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final ConsentService consents = mock(ConsentService.class);
    private final NotificationSettingsService service = new NotificationSettingsService(repository, users, consents);
    private final UUID userId = UUID.randomUUID();
    private final CurrentUser caller = new CurrentUser(userId, Role.PARENT, null, false, 0, Instant.now());

    NotificationSettingsServiceTest() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private NotificationSettings existing(boolean marketing) {
        NotificationSettings row = NotificationSettings.builder()
                .user(AppUser.builder().id(userId).role(Role.PARENT).build())
                .marketingEnabled(marketing).lessonReminderEnabled(true).lessonReportEnabled(true)
                .updatedAt(Instant.now()).build();
        when(repository.findById(userId)).thenReturn(Optional.of(row));
        return row;
    }

    /** 동화 완주 뒤 안내에서 켜면 설정과 동의 기록이 함께 남아 홍보 메일 대상이 된다. */
    @Test
    void storyEndOptInRecordsConsent() {
        when(repository.findById(userId)).thenReturn(Optional.empty());
        when(users.getReferenceById(userId)).thenReturn(AppUser.builder().id(userId).role(Role.PARENT).build());

        var response = service.update(caller, new UpdateNotificationSettingsRequest(true, null, null, "STORY_END"));

        assertTrue(response.marketingEnabled());
        verify(consents).recordMarketingChange(userId, true, "STORY_END");
    }

    @Test
    void myPageToggleOffRecordsWithdrawalAndSameValueRecordsNothing() {
        existing(true);
        service.update(caller, new UpdateNotificationSettingsRequest(false, null, null, null));
        verify(consents).recordMarketingChange(userId, false, "MYPAGE");

        ConsentService quiet = mock(ConsentService.class);
        existing(true);
        new NotificationSettingsService(repository, users, quiet)
                .update(caller, new UpdateNotificationSettingsRequest(true, false, null, null));
        verify(quiet, never()).recordMarketingChange(any(), anyBoolean(), anyString());
    }

    @Test
    void mailLinkTurnsMarketingOffAndRecordsTheWithdrawalOnce() {
        when(users.findById(userId)).thenReturn(Optional.of(AppUser.builder().id(userId).role(Role.PARENT).build()));
        NotificationSettings row = existing(true);
        assertTrue(service.turnOffMarketingFromLink(userId));
        assertTrue(service.turnOffMarketingFromLink(userId));
        org.junit.jupiter.api.Assertions.assertFalse(row.isMarketingEnabled());
        verify(consents, org.mockito.Mockito.times(1)).recordMarketingChange(userId, false, "MAIL_LINK");

        UUID gone = UUID.randomUUID();
        when(users.findById(gone)).thenReturn(Optional.empty());
        org.junit.jupiter.api.Assertions.assertFalse(service.turnOffMarketingFromLink(gone));
    }

    @Test
    void unknownSourceIsRejected() {
        existing(false);
        ApiException e = assertThrows(ApiException.class,
                () -> service.update(caller, new UpdateNotificationSettingsRequest(true, null, null, "EMAIL_LINK")));
        assertEquals(ErrorCode.VALIDATION_FAILED, e.code());
        verify(consents, never()).recordMarketingChange(any(), anyBoolean(), anyString());
    }

    /** 모험대 알림은 마케팅 동의와 따로 바뀌고, 새 행이면 둘 다 켜진 채 시작한다. */
    @Test
    void adventureTogglesAreSavedWithoutConsentRecord() {
        when(repository.findById(userId)).thenReturn(Optional.empty());
        when(users.getReferenceById(userId)).thenReturn(AppUser.builder().id(userId).role(Role.PARENT).build());

        var response = service.update(caller, new UpdateNotificationSettingsRequest(null, null, null, null, false, null));

        assertEquals(false, response.adventureOpenEnabled());
        assertEquals(true, response.adventureReportEnabled());
        verify(consents, never()).recordMarketingChange(any(), anyBoolean(), anyString());
    }
}
