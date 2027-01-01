package com.qstory.backend.winterprereg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.service.EmailVerificationMailer;
import com.qstory.backend.identity.service.EmailVerificationService;
import com.qstory.backend.mailoptout.MailOptOut;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

/** 187: 신청 기간, 회원·비회원 신청, 중복이면 기존 신청, 비회원 토큰 필수, 이메일로 이어 붙이기, 취소 후 다시 신청. */
class WinterPreregServiceTest {

    private static final String OPENS = "2026-12-28T00:00:00+09:00";
    private static final String CLOSES = "2027-01-04T00:00:00+09:00";
    private static final Instant DURING = Instant.parse("2026-12-30T03:00:00Z");

    private final WinterPreregRepository repo = mock(WinterPreregRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final EmailVerificationMailer mailer = mock(EmailVerificationMailer.class);
    private final PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    /** 저장소 대신 쓰는 메모리 표. 부분 유일 인덱스(행사, 이메일, 취소 안 됨)도 흉내 낸다. */
    private final List<WinterPrereg> table = new ArrayList<>();
    private final UUID userId = UUID.randomUUID();

    private WinterPreregService at(Instant now) {
        return new WinterPreregService(repo, users, verification, mailer, txManager, Runnable::run, OPENS, CLOSES,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private final WinterPreregService service = at(DURING);

    @BeforeEach
    void setUp() {
        when(mailer.available()).thenReturn(true);
        when(verification.mailAvailable()).thenReturn(true);
        when(repo.findFirstByEventCodeAndEmailAndCanceledAtIsNull(anyString(), anyString())).thenAnswer(i -> table.stream()
                .filter(r -> r.getEventCode().equals(i.getArgument(0)) && r.getEmail().equals(i.getArgument(1))
                        && r.getCanceledAt() == null)
                .findFirst());
        when(repo.findByEventCodeAndUserIdAndCanceledAtIsNullOrderByCreatedAtDesc(anyString(), any())).thenAnswer(i -> table.stream()
                .filter(r -> r.getEventCode().equals(i.getArgument(0)) && Objects.equals(r.getUserId(), i.getArgument(1))
                        && r.getCanceledAt() == null)
                .sorted(Comparator.comparing(WinterPrereg::getCreatedAt).reversed())
                .toList());
        when(repo.saveAndFlush(any())).thenAnswer(i -> {
            WinterPrereg row = i.getArgument(0);
            boolean taken = table.stream().anyMatch(r -> r.getCanceledAt() == null
                    && r.getEventCode().equals(row.getEventCode()) && r.getEmail().equals(row.getEmail()));
            if (taken) throw new DataIntegrityViolationException("winter_prereg_active_email_uidx");
            table.add(row);
            return row;
        });
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        member("Parent@Example.com");
    }

    private AppUser member(String email) {
        AppUser user = AppUser.builder().id(userId).role(Role.PARENT).loginId("parent01").email(email).build();
        when(users.findById(userId)).thenReturn(Optional.of(user));
        return user;
    }

    private static WinterPreregDtos.MemberRequest memberRequest(String product, Boolean privacy, Boolean optIn) {
        return new WinterPreregDtos.MemberRequest(product, privacy, optIn, "home_banner", "Insta gram!");
    }

    private static WinterPreregDtos.GuestRequest guestRequest(String email, String token) {
        return new WinterPreregDtos.GuestRequest(email, token, "premium", true, false, null, null);
    }

    private WinterPrereg guestRow(String email) {
        WinterPrereg row = new WinterPrereg();
        row.setId(UUID.randomUUID());
        row.setEventCode(WinterPreregService.EVENT_CODE);
        row.setEmail(email);
        row.setPrivacyAgreedAt(DURING.minusSeconds(3600));
        row.setCreatedAt(DURING.minusSeconds(3600));
        table.add(row);
        return row;
    }

    @Test
    void windowOpensAtMidnightKstAndClosesAtTheCloseInstant() {
        assertFalse(at(Instant.parse("2026-12-27T14:59:59Z")).status().open());
        WinterPreregDtos.Status open = at(Instant.parse("2026-12-27T15:00:00Z")).status();
        assertTrue(open.open());
        assertEquals("winter-2027-1", open.eventCode());
        assertEquals("2026-12-28T00:00+09:00", open.opensAt().toString());
        assertEquals("2027-01-04T00:00+09:00", open.closesAt().toString());
        assertTrue(open.guestVerificationAvailable());
        assertTrue(at(Instant.parse("2027-01-03T14:59:59Z")).status().open());
        assertFalse(at(Instant.parse("2027-01-03T15:00:00Z")).status().open());

        when(verification.mailAvailable()).thenReturn(false);
        assertFalse(service.status().guestVerificationAvailable());
    }

    @Test
    void applyOutsideTheWindowIs409WithAKoreanMessage() {
        ApiException before = assertThrows(ApiException.class,
                () -> at(Instant.parse("2026-12-27T10:00:00Z")).applyMember(userId, memberRequest(null, true, true)));
        assertEquals(ErrorCode.WINTER_PREREG_CLOSED, before.code());
        assertEquals(409, before.statusCode());
        assertEquals("사전신청은 12월 28일 0시에 열려요.", before.getMessage());

        ApiException after = assertThrows(ApiException.class,
                () -> at(Instant.parse("2027-01-04T00:00:00Z")).applyGuest(guestRequest("g@b.co", "tok")));
        assertEquals(ErrorCode.WINTER_PREREG_CLOSED, after.code());
        assertEquals("사전 신청이 끝났어요. 1월 이용권은 1월 11일까지 일반가로 구매할 수 있어요.", after.getMessage());
        assertTrue(table.isEmpty());
    }

    @Test
    void privacyConsentAndProductAreValidated() {
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.applyMember(userId, memberRequest(null, false, true))).code());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.applyMember(userId, memberRequest(null, null, true))).code());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.applyMember(userId, memberRequest("GOLD", true, true))).code());
        assertEquals(400, assertThrows(ApiException.class, () -> service.applyMember(userId, null)).statusCode());
        assertTrue(table.isEmpty());
    }

    @Test
    void memberApplyUsesAccountEmailAndSendsConfirmation() throws Exception {
        WinterPreregDtos.SubmitResult result = service.applyMember(userId, memberRequest("basic", true, true));

        assertTrue(result.created());
        WinterPreregDtos.Application app = result.application();
        assertEquals("parent@example.com", app.email());
        assertEquals("BASIC", app.product());
        assertTrue(app.purchaseMailOptIn());
        assertTrue(app.member());
        assertEquals("winter-2027-1", app.eventCode());
        assertEquals("+09:00", app.createdAt().getOffset().toString());
        WinterPrereg row = table.get(0);
        assertEquals(userId, row.getUserId());
        assertEquals(DURING, row.getPrivacyAgreedAt());
        assertEquals(DURING, row.getPurchaseMailOptInAt());
        assertEquals("home_banner", row.getEntryFrom());
        assertEquals("instagram", row.getUtmSource());
        verify(mailer).sendWinterPreregConfirmed("parent@example.com", "BASIC", true, true);
        verify(repo).markConfirmationSent(row.getId(), DURING);
    }

    @Test
    void duplicateMemberApplyReturnsTheExistingApplication() throws Exception {
        WinterPreregDtos.SubmitResult first = service.applyMember(userId, memberRequest(null, true, false));
        WinterPreregDtos.SubmitResult again = service.applyMember(userId, memberRequest("PREMIUM", true, true));

        assertFalse(again.created());
        assertEquals(first.application().id(), again.application().id());
        assertNull(again.application().product());
        assertEquals(1, table.size());
        assertNull(table.get(0).getPurchaseMailOptInAt());
        verify(mailer, times(1)).sendWinterPreregConfirmed(anyString(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void memberApplyAdoptsAnEarlierGuestApplicationWithTheSameEmail() throws Exception {
        WinterPrereg guest = guestRow("parent@example.com");
        WinterPreregDtos.SubmitResult result = service.applyMember(userId, memberRequest(null, true, true));
        assertFalse(result.created());
        assertEquals(guest.getId(), result.application().id());
        assertEquals(userId, guest.getUserId());
        verify(mailer, never()).sendWinterPreregConfirmed(anyString(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void memberWithoutAnyEmailIsRefused() {
        member(null);
        ApiException e = assertThrows(ApiException.class,
                () -> service.applyMember(userId, memberRequest(null, true, true)));
        assertEquals(ErrorCode.WINTER_PREREG_EMAIL_MISSING, e.code());
        assertEquals(409, e.statusCode());
    }

    @Test
    void guestApplyConsumesTheTokenForThatEmail() throws Exception {
        WinterPreregDtos.SubmitResult result = service.applyGuest(guestRequest(" Guest@B.co ", "tok"));

        assertTrue(result.created());
        assertEquals("guest@b.co", result.application().email());
        assertEquals("PREMIUM", result.application().product());
        assertFalse(result.application().member());
        assertFalse(result.application().purchaseMailOptIn());
        verify(verification).consumeStrict("guest@b.co", "tok");
        verify(mailer).sendWinterPreregConfirmed("guest@b.co", "PREMIUM", false, false);
    }

    @Test
    void guestApplyWithoutAValidTokenSavesNothing() throws Exception {
        doThrow(ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_REQUIRED, "이메일 인증을 먼저 해 주세요."))
                .when(verification).consumeStrict("guest@b.co", null);
        assertEquals(ErrorCode.EMAIL_VERIFICATION_REQUIRED, assertThrows(ApiException.class,
                () -> service.applyGuest(guestRequest("guest@b.co", null))).code());
        doThrow(ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_EXPIRED, "만료", 410))
                .when(verification).consumeStrict("guest@b.co", "stale");
        assertEquals(410, assertThrows(ApiException.class,
                () -> service.applyGuest(guestRequest("guest@b.co", "stale"))).statusCode());
        assertTrue(table.isEmpty());
        verify(mailer, never()).sendWinterPreregConfirmed(anyString(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void guestWithARegisteredEmailCanApplyWithEmailVerification() {
        // 이 브라우저에 로그인하지 않은 기존 회원. 인증 토큰만 맞으면 받고, 로그인하면 GET /me가 계정에 이어 붙인다.
        when(users.existsActiveEmail("parent@example.com")).thenReturn(true);
        var result = service.applyGuest(guestRequest("Parent@Example.com", "tok"));
        assertTrue(result.created());
        assertEquals("parent@example.com", result.application().email());
        verify(verification).consumeStrict("parent@example.com", "tok");
        assertEquals(1, table.size());
    }

    @Test
    void guestAlreadyAppliedGetsTheExistingOneAfterTheTokenCheck() throws Exception {
        WinterPrereg existing = guestRow("guest@b.co");
        WinterPreregDtos.SubmitResult result = service.applyGuest(guestRequest("guest@b.co", "tok"));
        assertFalse(result.created());
        assertEquals(existing.getId(), result.application().id());
        verify(verification).consumeStrict("guest@b.co", "tok");
        assertEquals(1, table.size());
        verify(mailer, never()).sendWinterPreregConfirmed(anyString(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void guestLookupShowsTheApplicationOnlyAfterTheTokenCheck() {
        guestRow("guest@b.co");
        WinterPreregDtos.GuestLookup found = at(Instant.parse("2027-01-08T03:00:00Z"))
                .lookupGuest(new WinterPreregDtos.GuestLookupRequest(" Guest@B.co ", "tok"));
        assertTrue(found.applied());
        assertEquals("guest@b.co", found.application().email());
        verify(verification).consumeStrict("guest@b.co", "tok");
        assertNull(found.guestKey()); // 서명 키가 없으면 열쇠를 주지 않는다.
    }

    @Test
    void guestLookupWithoutAnApplicationSaysSo() {
        WinterPreregDtos.GuestLookup none = service.lookupGuest(new WinterPreregDtos.GuestLookupRequest("none@b.co", "tok"));
        assertFalse(none.applied());
        assertNull(none.application());
        assertNull(none.guestKey());
    }

    private WinterPreregService withKeys(Instant now) {
        WinterPreregService s = at(now);
        s.setOptOut(new MailOptOut("test-secret", "https://web.test", Clock.fixed(now, ZoneOffset.UTC)));
        when(repo.findById(any())).thenAnswer(i -> table.stream().filter(r -> r.getId().equals(i.getArgument(0))).findFirst());
        return s;
    }

    @Test
    void guestLookupGivesAKeyThatTurnsOffMailButKeepsTheApplication() {
        WinterPrereg row = guestRow("guest@b.co");
        row.setPurchaseMailOptIn(true);
        row.setPurchaseMailOptInAt(DURING);
        WinterPreregService s = withKeys(DURING);
        WinterPreregDtos.GuestLookup found = s.lookupGuest(new WinterPreregDtos.GuestLookupRequest("guest@b.co", "tok"));
        assertNotNull(found.guestKey());
        assertNotNull(found.guestKeyExpiresAt());

        WinterPreregDtos.Mine after = s.guestUpdateMail(new WinterPreregDtos.GuestMailRequest(found.guestKey(), false));
        assertFalse(after.application().purchaseMailOptIn());
        assertFalse(row.isPurchaseMailOptIn());
        assertNull(row.getPurchaseMailOptInAt());
        assertNull(row.getCanceledAt());
    }

    @Test
    void guestKeyCancelsOnlyThatApplicationAndExpiresAfterThirtyMinutes() {
        WinterPrereg row = guestRow("guest@b.co");
        WinterPreregService s = withKeys(DURING);
        String key = s.lookupGuest(new WinterPreregDtos.GuestLookupRequest("guest@b.co", "tok")).guestKey();

        WinterPreregService late = withKeys(DURING.plusSeconds(31 * 60));
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> late.guestCancel(new WinterPreregDtos.GuestKeyRequest(key))).code());
        assertNull(row.getCanceledAt());

        s.guestCancel(new WinterPreregDtos.GuestKeyRequest(key));
        assertNotNull(row.getCanceledAt());
        s.guestCancel(new WinterPreregDtos.GuestKeyRequest(key)); // 두 번 눌러도 조용히 끝난다.
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(ApiException.class,
                () -> s.guestUpdateMail(new WinterPreregDtos.GuestMailRequest(key, false))).code());
    }

    @Test
    void guestEndpointsRejectForgedOrOtherPurposeKeys() {
        WinterPrereg row = guestRow("guest@b.co");
        WinterPreregService s = withKeys(DURING);
        MailOptOut other = new MailOptOut("other-secret", "https://web.test", Clock.fixed(DURING, ZoneOffset.UTC));
        String forged = other.sign(MailOptOut.Purpose.GUEST_PREREG, row.getId());
        String mailLink = new MailOptOut("test-secret", "https://web.test", Clock.fixed(DURING, ZoneOffset.UTC))
                .sign(MailOptOut.Purpose.PREREG_MAIL, row.getId());
        for (String bad : new String[] {forged, mailLink, "garbage", null}) {
            assertThrows(ApiException.class, () -> s.guestCancel(new WinterPreregDtos.GuestKeyRequest(bad)));
        }
        assertNull(row.getCanceledAt());
    }

    @Test
    void mailLinkTurnsOffOnlyTheMailAndIsIdempotent() {
        WinterPrereg row = guestRow("guest@b.co");
        row.setPurchaseMailOptIn(true);
        WinterPreregService s = withKeys(DURING);
        assertTrue(s.turnOffMailFromLink(row.getId()));
        assertTrue(s.turnOffMailFromLink(row.getId()));
        assertFalse(row.isPurchaseMailOptIn());
        assertNull(row.getCanceledAt());
        assertFalse(s.turnOffMailFromLink(UUID.randomUUID()));
    }

    @Test
    void guestLookupWithoutAValidTokenRevealsNothing() {
        guestRow("guest@b.co");
        doThrow(ApiException.contractError(ErrorCode.EMAIL_VERIFICATION_REQUIRED, "이메일 인증을 먼저 해 주세요."))
                .when(verification).consumeStrict("guest@b.co", null);
        assertEquals(ErrorCode.EMAIL_VERIFICATION_REQUIRED, assertThrows(ApiException.class,
                () -> service.lookupGuest(new WinterPreregDtos.GuestLookupRequest("guest@b.co", null))).code());
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> service.lookupGuest(new WinterPreregDtos.GuestLookupRequest("not-an-email", "tok"))).code());
    }

    @Test
    void mineFindsAndLinksAGuestApplicationByAccountEmail() {
        assertFalse(service.mine(userId).applied());
        WinterPrereg guest = guestRow("parent@example.com");

        WinterPreregDtos.Mine mine = service.mine(userId);
        assertTrue(mine.applied());
        assertEquals(guest.getId(), mine.application().id());
        assertTrue(mine.application().member());
        assertEquals(userId, guest.getUserId());
        verify(repo).save(guest);
    }

    @Test
    void mineDoesNotStealAnApplicationLinkedToAnotherAccount() {
        WinterPrereg other = guestRow("parent@example.com");
        UUID otherUser = UUID.randomUUID();
        other.setUserId(otherUser);
        WinterPreregDtos.Mine mine = service.mine(userId);
        assertTrue(mine.applied());
        assertEquals(otherUser, other.getUserId());
    }

    @Test
    void cancelThenReapplyCreatesANewRow() {
        WinterPreregDtos.SubmitResult first = service.applyMember(userId, memberRequest("BASIC", true, true));
        service.cancel(userId);
        assertNotNull(table.get(0).getCanceledAt());
        assertFalse(service.mine(userId).applied());

        WinterPreregDtos.SubmitResult second = service.applyMember(userId, memberRequest("PREMIUM", true, false));
        assertTrue(second.created());
        assertEquals(2, table.size());
        assertFalse(first.application().id().equals(second.application().id()));
        assertEquals("PREMIUM", service.mine(userId).application().product());
    }

    @Test
    void purchaseMailCanBeTurnedOffAndOnWithoutLosingTheApplication() {
        service.applyMember(userId, memberRequest("BASIC", true, true));
        WinterPrereg row = table.get(0);
        assertNotNull(row.getPurchaseMailOptInAt());

        WinterPreregDtos.Mine off = service.updatePurchaseMail(userId, new WinterPreregDtos.MailRequest(false));
        assertTrue(off.applied());
        assertFalse(off.application().purchaseMailOptIn());
        assertNull(row.getPurchaseMailOptInAt());
        assertNull(row.getCanceledAt());

        Instant later = Instant.parse("2027-01-05T03:00:00Z");
        WinterPreregDtos.Mine on = at(later).updatePurchaseMail(userId, new WinterPreregDtos.MailRequest(true));
        assertTrue(on.application().purchaseMailOptIn());
        assertEquals(later, row.getPurchaseMailOptInAt());
    }

    @Test
    void purchaseMailChangeNeedsAValueAnApplicationAndAParent() {
        ApiException missing = assertThrows(ApiException.class,
                () -> service.updatePurchaseMail(userId, new WinterPreregDtos.MailRequest(null)));
        assertEquals(ErrorCode.VALIDATION_FAILED, missing.code());

        ApiException none = assertThrows(ApiException.class,
                () -> service.updatePurchaseMail(userId, new WinterPreregDtos.MailRequest(true)));
        assertEquals(ErrorCode.NOT_FOUND, none.code());

        guestRow("teacher@example.com");
        AppUser teacher = AppUser.builder().id(userId).role(Role.TUTOR).loginId("t01").email("teacher@example.com").build();
        when(users.findById(userId)).thenReturn(Optional.of(teacher));
        ApiException forbidden = assertThrows(ApiException.class,
                () -> service.updatePurchaseMail(userId, new WinterPreregDtos.MailRequest(false)));
        assertEquals(ErrorCode.FORBIDDEN, forbidden.code());
    }

    @Test
    void purchaseMailChangeLinksAGuestApplication() {
        WinterPrereg guest = guestRow("parent@example.com");
        service.updatePurchaseMail(userId, new WinterPreregDtos.MailRequest(true));
        assertEquals(userId, guest.getUserId());
        assertTrue(guest.isPurchaseMailOptIn());
    }

    @Test
    void cancelWithNothingToCancelIsQuiet() {
        service.cancel(userId);
        verify(repo, never()).save(any());
    }

    @Test
    void concurrentDuplicateReturnsTheRowThatWon() {
        // lookup에서는 비어 보였지만 저장할 때 다른 요청이 먼저 넣은 경우.
        WinterPrereg winner = new WinterPrereg();
        winner.setId(UUID.randomUUID());
        winner.setEventCode(WinterPreregService.EVENT_CODE);
        winner.setEmail("guest@b.co");
        winner.setCreatedAt(DURING);
        when(repo.findFirstByEventCodeAndEmailAndCanceledAtIsNull(WinterPreregService.EVENT_CODE, "guest@b.co"))
                .thenReturn(Optional.empty(), Optional.of(winner));
        doThrow(new DataIntegrityViolationException("dup")).when(repo).saveAndFlush(any());

        WinterPreregDtos.SubmitResult result = service.applyGuest(guestRequest("guest@b.co", "tok"));
        assertFalse(result.created());
        assertEquals(winner.getId(), result.application().id());
    }

    @Test
    void confirmationFailureIsRetriedOnceAndDoesNotFailTheRequest() throws Exception {
        doThrow(new RuntimeException("smtp down")).when(mailer).sendWinterPreregConfirmed(anyString(), any(), anyBoolean(), anyBoolean());
        assertTrue(service.applyMember(userId, memberRequest(null, true, true)).created());
        verify(mailer, times(2)).sendWinterPreregConfirmed(eq("parent@example.com"), any(), eq(true), eq(true));
        verify(repo, never()).markConfirmationSent(any(), any());
    }

    @Test
    void markFailureAfterSendDoesNotSendTheMailAgain() throws Exception {
        doThrow(new RuntimeException("db down")).when(repo).markConfirmationSent(any(), any());
        assertTrue(service.applyMember(userId, memberRequest(null, true, true)).created());
        verify(mailer, times(1)).sendWinterPreregConfirmed(eq("parent@example.com"), any(), eq(true), eq(true));
        verify(repo, times(1)).markConfirmationSent(any(), any());
    }

    @Test
    void onlyParentAccountsCanApplyOrSeeAnApplication() {
        AppUser user = member("teacher@example.com");
        WinterPrereg guestRow = new WinterPrereg();
        guestRow.setId(UUID.randomUUID());
        guestRow.setEventCode(WinterPreregService.EVENT_CODE);
        guestRow.setEmail("teacher@example.com");
        guestRow.setCreatedAt(DURING);
        // 보호자였다면 이메일로 찾아 이어 붙였을 비회원 신청이다.
        when(repo.findFirstByEventCodeAndEmailAndCanceledAtIsNull(WinterPreregService.EVENT_CODE, "teacher@example.com"))
                .thenReturn(Optional.of(guestRow));
        for (Role role : new Role[] {Role.TUTOR, Role.DIRECTOR, Role.STAFF, Role.QA}) {
            user.setRole(role);
            ApiException error = assertThrows(ApiException.class,
                    () -> service.applyMember(userId, memberRequest(null, true, true)));
            assertEquals(ErrorCode.FORBIDDEN, error.code());
            assertEquals(403, error.statusCode());
            assertFalse(service.mine(userId).applied());
        }
        verify(repo, never()).saveAndFlush(any());
        verify(repo, never()).save(any());
        assertNull(guestRow.getUserId());
    }

    @Test
    void noConfirmationToUndeliverableAddressesOrWithoutMail() throws Exception {
        member("qa01@qstory.invalid");
        assertTrue(service.applyMember(userId, memberRequest(null, true, true)).created());
        when(mailer.available()).thenReturn(false);
        assertTrue(service.applyGuest(guestRequest("g2@b.co", "tok")).created());
        verify(mailer, never()).sendWinterPreregConfirmed(anyString(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    void tagsAreCleanedLikeAcquisition() {
        assertNull(WinterPreregService.tag("  !!  "));
        assertEquals("kakao_ch", WinterPreregService.tag(" Kakao_CH "));
        assertEquals(80, WinterPreregService.tag("a".repeat(200)).length());
    }
}
