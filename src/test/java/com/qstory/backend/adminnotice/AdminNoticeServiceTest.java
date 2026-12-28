package com.qstory.backend.adminnotice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.qstory.backend.adminmail.MailAudience;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.push.service.FcmClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;

class AdminNoticeServiceTest {

    // 한국 시간 2026-12-19 14:00 = UTC 05:00. 광고 알림을 보낼 수 있는 시간.
    private static final Clock DAY = Clock.fixed(Instant.parse("2026-12-19T05:00:00Z"), ZoneOffset.UTC);
    // 한국 시간 22:30 = UTC 13:30.
    private static final Clock NIGHT = Clock.fixed(Instant.parse("2026-12-19T13:30:00Z"), ZoneOffset.UTC);

    private final QaAccessService access = mock(QaAccessService.class);
    private final AdminNoticeRepository repository = mock(AdminNoticeRepository.class);
    private final NotificationPublisher publisher = mock(NotificationPublisher.class);
    private final FcmClient fcm = mock(FcmClient.class);
    private final Executor executor = Runnable::run;
    private final AppUser manager = AppUser.builder().id(UUID.randomUUID()).role(Role.STAFF).displayName("운영").build();

    private final UUID parent = UUID.randomUUID();
    private final UUID tutor = UUID.randomUUID();
    private final List<AdminNoticeRepository.Recipient> two = List.of(
            new AdminNoticeRepository.Recipient(parent, Role.PARENT), new AdminNoticeRepository.Recipient(tutor, Role.TUTOR));

    private AdminNoticeService service(Clock clock) {
        return new AdminNoticeService(access, repository, publisher, fcm, executor, clock);
    }

    @Test
    void nonManagerCannotSeeAudience() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "no", 403));
        assertThatThrownBy(() -> service(DAY).audience()).isInstanceOf(ApiException.class);
        verifyNoInteractions(repository, publisher);
    }

    @Test
    void audienceReportsCountsAndLinks() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.recipients(MailAudience.MARKETING)).thenReturn(two.subList(0, 1));
        when(repository.recipients(MailAudience.ALL)).thenReturn(two);
        when(repository.pushReachable(MailAudience.ALL)).thenReturn(1);
        when(fcm.enabled()).thenReturn(true);

        var audience = service(NIGHT).audience();

        assertThat(audience.marketing()).isEqualTo(1);
        assertThat(audience.all()).isEqualTo(2);
        assertThat(audience.allPush()).isEqualTo(1);
        assertThat(audience.pushEnabled()).isTrue();
        assertThat(audience.adQuietNow()).isTrue();
        assertThat(audience.links()).extracting(AdminNoticeService.LinkOption::key).contains("NONE", "LIBRARY", "SUBSCRIPTION");
    }

    @Test
    void marketingCampaignAddsAdMarksAndRoleLinks() {
        UUID id = UUID.randomUUID();
        when(access.requireManager()).thenReturn(manager);
        when(repository.recipients(MailAudience.MARKETING)).thenReturn(two);
        when(repository.createCampaign(any(), any(), any(), any(), anyInt(), anyInt(), any())).thenReturn(id);
        doThrow(new RuntimeException("db")).when(publisher).publish(eq(tutor), any(), any(), any(), any(), any());

        var started = service(DAY).startCampaign(" 새 동화 ", "겨울 동화가 왔어요", MailAudience.MARKETING, NoticeLink.LIBRARY, 2);

        assertThat(started.recipientCount()).isEqualTo(2);
        verify(publisher).publish(eq(parent), eq("admin-notice"), eq("(광고) 새 동화"),
                argThat(b -> b.startsWith("겨울 동화가 왔어요") && b.contains("수신 거부")), eq("/library"), eq("admin-notice:" + id));
        verify(publisher).publish(eq(tutor), any(), any(), any(), eq("/tutor/library"), any());
        verify(repository).finish(id, 1, 1);
    }

    @Test
    void allCampaignHasNoAdMarks() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.recipients(MailAudience.ALL)).thenReturn(two.subList(0, 1));
        when(repository.createCampaign(any(), any(), any(), any(), anyInt(), anyInt(), any())).thenReturn(UUID.randomUUID());

        service(NIGHT).startCampaign("점검 안내", "오늘 밤 점검해요", MailAudience.ALL, NoticeLink.NONE, 1);

        verify(publisher).publish(eq(parent), any(), eq("점검 안내"), eq("오늘 밤 점검해요"), isNull(), any());
    }

    @Test
    void marketingRefusedAtNight() {
        when(access.requireManager()).thenReturn(manager);
        assertThatThrownBy(() -> service(NIGHT).startCampaign("제목", "본문", MailAudience.MARKETING, NoticeLink.HOME, 1))
                .isInstanceOf(ApiException.class).hasMessageContaining("밤 9시");
        verify(repository, never()).createCampaign(any(), any(), any(), any(), anyInt(), anyInt(), any());
    }

    @Test
    void campaignRefusesWhenCountChanged() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.recipients(MailAudience.ALL)).thenReturn(two);
        assertThatThrownBy(() -> service(DAY).startCampaign("제목", "본문", MailAudience.ALL, NoticeLink.HOME, 3))
                .isInstanceOf(ApiException.class).hasMessageContaining("2명");
        verifyNoInteractions(publisher);
    }

    @Test
    void campaignRefusedWhileAnotherIsSending() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.sendingInProgress()).thenReturn(true);
        assertThatThrownBy(() -> service(DAY).startCampaign("제목", "본문", MailAudience.ALL, NoticeLink.HOME, 2))
                .isInstanceOf(ApiException.class).hasMessageContaining("보내는 중");
    }

    @Test
    void testGoesToManagerOnlyEvenAtNight() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.activeDevices(manager.getId())).thenReturn(0);
        when(fcm.enabled()).thenReturn(true);

        var result = service(NIGHT).sendTest("제목", "본문", MailAudience.MARKETING, NoticeLink.MYPAGE);

        assertThat(result.devices()).isZero();
        verify(publisher).publish(eq(manager.getId()), eq("admin-notice"), eq("(광고) 제목"), any(), eq("/mypage"), isNull());
        verify(repository, never()).recipients(any());
    }

    @Test
    void validatesTitleAndBody() {
        assertThatThrownBy(() -> AdminNoticeService.validate("", "본문")).hasMessageContaining("제목");
        assertThatThrownBy(() -> AdminNoticeService.validate("두\n줄", "본문")).hasMessageContaining("한 줄");
        assertThatThrownBy(() -> AdminNoticeService.validate("가".repeat(61), "본문")).hasMessageContaining("60자");
        assertThatThrownBy(() -> AdminNoticeService.validate("제목", " ")).hasMessageContaining("내용");
        assertThatThrownBy(() -> AdminNoticeService.validate("제목", "가".repeat(301))).hasMessageContaining("300자");
    }

    @Test
    void linksFollowRole() {
        assertThat(NoticeLink.HOME.pathFor(Role.DIRECTOR)).isEqualTo("/organization");
        assertThat(NoticeLink.LIBRARY.pathFor(Role.DIRECTOR)).isEqualTo("/organization");
        assertThat(NoticeLink.SUBSCRIPTION.pathFor(Role.DIRECTOR)).isEqualTo("/organization/subscription");
        assertThat(NoticeLink.SUBSCRIPTION.pathFor(Role.PARENT)).isEqualTo("/mypage/subscription");
        assertThat(NoticeLink.NONE.pathFor(Role.PARENT)).isNull();
    }

    @Test
    void quietHoursBoundaries() {
        assertThat(service(Clock.fixed(Instant.parse("2026-12-19T11:59:00Z"), ZoneOffset.UTC)).adQuietNow()).isFalse(); // 20:59
        assertThat(service(Clock.fixed(Instant.parse("2026-12-19T12:00:00Z"), ZoneOffset.UTC)).adQuietNow()).isTrue();  // 21:00
        assertThat(service(Clock.fixed(Instant.parse("2026-12-18T22:59:00Z"), ZoneOffset.UTC)).adQuietNow()).isTrue();  // 07:59
        assertThat(service(Clock.fixed(Instant.parse("2026-12-18T23:00:00Z"), ZoneOffset.UTC)).adQuietNow()).isFalse(); // 08:00
    }
    @Test
    void winterPreregAudienceRefusedForNotices() {
        when(access.requireManager()).thenReturn(manager);
        var service = service(DAY);
        assertThatThrownBy(() -> service.startCampaign("t", "b", MailAudience.WINTER_PREREG_PURCHASE, NoticeLink.NONE, 1))
                .isInstanceOf(ApiException.class).hasMessageContaining("메일로");
        assertThatThrownBy(() -> service.sendTest("t", "b", MailAudience.WINTER_PREREG_PURCHASE, NoticeLink.NONE))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.sendTest("t", "b", MailAudience.MARKETING_NOT_PREREG, NoticeLink.NONE))
                .isInstanceOf(ApiException.class).hasMessageContaining("메일로");
        verifyNoInteractions(publisher);
        verify(repository, never()).recipients(any());
    }
}
