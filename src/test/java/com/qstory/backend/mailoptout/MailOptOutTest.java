package com.qstory.backend.mailoptout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.parent.notification.service.NotificationSettingsService;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MailOptOutTest {

    private static final Instant NOW = Instant.parse("2027-01-04T00:00:00Z");
    private final MailOptOut optOut = at(NOW);

    private static MailOptOut at(Instant now) {
        return new MailOptOut("secret", "https://web.test/", Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void signedKeyRoundTripsOnlyForItsPurposeAndUntilItExpires() {
        UUID id = UUID.randomUUID();
        String key = optOut.sign(MailOptOut.Purpose.GUEST_PREREG, id);
        assertThat(optOut.verify(key, MailOptOut.Purpose.GUEST_PREREG)).contains(id);
        assertThat(optOut.verify(key, MailOptOut.Purpose.PREREG_MAIL)).isEmpty();
        assertThat(at(NOW.plus(Duration.ofMinutes(29))).verify(key, MailOptOut.Purpose.GUEST_PREREG)).contains(id);
        assertThat(at(NOW.plus(Duration.ofMinutes(31))).verify(key, MailOptOut.Purpose.GUEST_PREREG)).isEmpty();
        String mail = optOut.sign(MailOptOut.Purpose.PREREG_MAIL, id);
        assertThat(at(NOW.plus(Duration.ofDays(399))).verify(mail, MailOptOut.Purpose.PREREG_MAIL)).contains(id);
    }

    @Test
    void tamperedOrForeignKeysFail() {
        UUID id = UUID.randomUUID();
        String key = optOut.sign(MailOptOut.Purpose.MARKETING, id);
        String other = new MailOptOut("other", "https://web.test", Clock.fixed(NOW, ZoneOffset.UTC))
                .sign(MailOptOut.Purpose.MARKETING, id);
        assertThat(optOut.read(other)).isEmpty();
        assertThat(optOut.read(key.substring(0, key.length() - 2) + "AA")).isEmpty();
        assertThat(optOut.read("x.y")).isEmpty();
        assertThat(optOut.read("")).isEmpty();
        assertThat(optOut.read(null)).isEmpty();
    }

    @Test
    void withoutASecretLinksFallBackToTheOldPageAndKeysAreRejected() {
        MailOptOut off = new MailOptOut("", "https://web.test", Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(off.enabled()).isFalse();
        assertThat(off.sign(MailOptOut.Purpose.MARKETING, UUID.randomUUID())).isNull();
        assertThat(off.unsubscribeUrl(MailOptOut.Purpose.MARKETING, UUID.randomUUID())).isEqualTo("https://web.test/winter?view=me");
        assertThat(off.read(optOut.sign(MailOptOut.Purpose.MARKETING, UUID.randomUUID()))).isEmpty();
        assertThat(optOut.unsubscribeUrl(MailOptOut.Purpose.MARKETING, UUID.randomUUID()))
                .startsWith("https://web.test/mail/unsubscribe?t=");
    }

    @Test
    void serviceRoutesByPurposeAndNeverAcceptsTheGuestKey() {
        WinterPreregService prereg = mock(WinterPreregService.class);
        NotificationSettingsService settings = mock(NotificationSettingsService.class);
        MailOptOutService service = new MailOptOutService(optOut, prereg, settings);
        UUID id = UUID.randomUUID();
        when(prereg.turnOffMailFromLink(id)).thenReturn(true);
        assertThat(service.unsubscribe(new MailOptOutService.Request(optOut.sign(MailOptOut.Purpose.PREREG_MAIL, id))))
                .isEqualTo(new MailOptOutService.Result("winter-prereg", true));
        when(settings.turnOffMarketingFromLink(id)).thenReturn(true);
        assertThat(service.unsubscribe(new MailOptOutService.Request(optOut.sign(MailOptOut.Purpose.MARKETING, id))))
                .isEqualTo(new MailOptOutService.Result("marketing", true));
        verify(settings).turnOffMarketingFromLink(id);

        MailOptOutService fresh = new MailOptOutService(optOut, mock(WinterPreregService.class), settings);
        assertThatThrownBy(() -> fresh.unsubscribe(new MailOptOutService.Request(optOut.sign(MailOptOut.Purpose.GUEST_PREREG, id))))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> fresh.unsubscribe(new MailOptOutService.Request("bad"))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> fresh.unsubscribe(null)).isInstanceOf(ApiException.class);
    }
}
