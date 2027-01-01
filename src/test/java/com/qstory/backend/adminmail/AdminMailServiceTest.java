package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.QaAccessService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class AdminMailServiceTest {

    private final QaAccessService access = mock(QaAccessService.class);
    private final AdminMailRepository repository = mock(AdminMailRepository.class);
    private final MailEventRepository events = mock(MailEventRepository.class);
    private final AdminMailSender sender = mock(AdminMailSender.class);
    private final MailImageRepository photos = mock(MailImageRepository.class);
    private final Executor executor = Runnable::run;
    /** Winter 1기 시드. 기본 서비스는 사전 신청 예고 단계(12-27 12:00 서울)에 있다. */
    private final MailEvent winter = MailEventFixtures.winter();
    private static final Instant BEFORE = MailEventFixtures.kst("2026-12-27T12:00:00");
    private static final Instant OPENS = MailEventFixtures.PRESALE_OPENS;
    private final AdminMailService service = at(BEFORE, "team@example.com");

    {
        when(events.events()).thenReturn(List.of(winter));
        when(events.event(winter.id())).thenReturn(Optional.of(winter));
    }

    private AdminMailService at(Instant now, String team) {
        return new AdminMailService(access, repository, events, photos, sender, executor, new ObjectMapper(), team,
                Clock.fixed(now, ZoneOffset.UTC));
    }
    private final AppUser manager = AppUser.builder().id(UUID.randomUUID()).role(Role.STAFF).displayName("운영").email("ops@example.com").build();

    private static final List<AdminMailRepository.Recipient> TWO = List.of(
            new AdminMailRepository.Recipient("가", "a@example.com"), new AdminMailRepository.Recipient("나", "b@example.com"));

    @Test
    void adMailsGetAPersonalOptOutLineAndServiceMailsDoNot() {
        AdminMailService s = at(BEFORE, "team@example.com");
        com.qstory.backend.mailoptout.MailOptOut optOut = new com.qstory.backend.mailoptout.MailOptOut("secret",
                "https://web.example", Clock.fixed(BEFORE, ZoneOffset.UTC));
        s.setOptOut(optOut);
        UUID user = UUID.randomUUID();
        var r = new AdminMailRepository.Recipient("가", "a@example.com", user);
        String url = s.unsubscribeUrl(MailAudience.MARKETING, r);
        org.assertj.core.api.Assertions.assertThat(url).startsWith("https://web.example/mail/unsubscribe?t=");
        org.assertj.core.api.Assertions.assertThat(optOut.verify(url.substring(url.indexOf("t=") + 2),
                com.qstory.backend.mailoptout.MailOptOut.Purpose.MARKETING)).contains(user);
        org.assertj.core.api.Assertions.assertThat(s.unsubscribeUrl(MailAudience.ALL, r)).isNull();
        var mail = AdminMailRenderer.render(MailAudience.MARKETING, "제목", "본문", "가", false, url);
        org.assertj.core.api.Assertions.assertThat(mail.text()).contains("수신 거부: " + url);
        org.assertj.core.api.Assertions.assertThat(mail.html()).contains("href=\"" + url + "\"");
        org.assertj.core.api.Assertions.assertThat(AdminMailRenderer.render(MailAudience.ALL, "제목", "본문", "가", false, url).text())
                .doesNotContain("수신 거부:");
    }

    @Test
    void nonManagerCannotSeeAudience() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "no", 403));
        assertThatThrownBy(service::audience).isInstanceOf(ApiException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void audienceCountsWinterPreregOptIns() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.recipients(MailAudience.MARKETING)).thenReturn(TWO.subList(0, 1));
        when(repository.recipients(MailAudience.ALL)).thenReturn(TWO);
        when(repository.recipients(MailAudience.WINTER_PREREG_PURCHASE)).thenReturn(TWO);
        when(repository.recipients(MailAudience.MARKETING_NOT_PREREG)).thenReturn(List.of());
        var audience = service.audience();
        assertThat(audience.marketing()).isEqualTo(1);
        assertThat(audience.all()).isEqualTo(2);
        assertThat(audience.winterPrereg()).isEqualTo(2);
        assertThat(audience.marketingNotPrereg()).isZero();
    }

    @Test
    void campaignRefusesWhenCountChanged() {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        when(repository.recipients(MailAudience.MARKETING)).thenReturn(TWO);
        assertThatThrownBy(() -> service.startCampaign("제목", "본문", MailAudience.MARKETING, null, 3))
                .isInstanceOf(ApiException.class).hasMessageContaining("2명");
        verify(repository, never()).createCampaign(any(), any(), any(), anyBoolean(), anyInt(), any());
    }

    @Test
    void campaignSendsToEveryoneAndFinishes() throws Exception {
        UUID id = UUID.randomUUID();
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        when(repository.recipients(MailAudience.MARKETING)).thenReturn(TWO);
        when(repository.createCampaign(any(), any(), any(), anyBoolean(), anyInt(), any())).thenReturn(id);
        doThrow(new RuntimeException("smtp")).when(sender).send(eq("b@example.com"), any(), anyMap(), any());

        var started = service.startCampaign("소식", "{이름}님", MailAudience.MARKETING, null, 2);

        assertThat(started.recipientCount()).isEqualTo(2);
        verify(sender).send(eq("a@example.com"), argThat(m -> m.subject().equals("(광고) 소식") && m.text().startsWith("가님")), anyMap(), isNull());
        verify(repository).finish(id, 1, 1);
    }

    @Test
    void campaignRefusedWhileAnotherIsSending() {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        when(repository.sendingInProgress()).thenReturn(true);
        assertThatThrownBy(() -> service.startCampaign("제목", "본문", MailAudience.ALL, null, 2))
                .isInstanceOf(ApiException.class).hasMessageContaining("보내는 중");
    }

    @Test
    void imageMustBeSmallImage() {
        var pdf = new MockMultipartFile("image", "a.pdf", "application/pdf", new byte[10]);
        assertThatThrownBy(() -> AdminMailService.image(pdf)).hasMessageContaining("이미지만");
        var big = new MockMultipartFile("image", "a.png", "image/png", new byte[(int) AdminMailService.MAX_IMAGE_BYTES + 1]);
        assertThatThrownBy(() -> AdminMailService.image(big)).hasMessageContaining("2MB");
        assertThat(AdminMailService.image(new MockMultipartFile("image", "a.png", "image/png", new byte[3])).contentType())
                .isEqualTo("image/png");
    }

    private static AdminMailRepository.Template welcomeRow(boolean enabled, String content) {
        return new AdminMailRepository.Template("환영", "", enabled, null, null, Instant.now(), content);
    }

    @Test
    void welcomeSkippedWhenTemplateOff() throws Exception {
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(welcomeRow(false, null)));
        service.sendWelcome(UUID.randomUUID());
        verify(sender, never()).send(any(), any(), anyMap(), any());
    }

    @Test
    void welcomeOnlyForParents() throws Exception {
        UUID user = UUID.randomUUID();
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(welcomeRow(true, null)));
        when(repository.welcomeRecipient(user)).thenReturn(Optional.of(
                new AdminMailRepository.WelcomeRecipient("김선생", "t@example.com", "TUTOR", true)));
        service.sendWelcome(user);
        verify(sender, never()).send(any(), any(), anyMap(), any());
    }

    private void parentSignsUp(UUID user, boolean marketing, String content) {
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(welcomeRow(true, content)));
        when(repository.welcomeRecipient(user)).thenReturn(Optional.of(
                new AdminMailRepository.WelcomeRecipient("지우", "j@example.com", "PARENT", marketing)));
    }

    @Test
    void marketingParentBeforePresaleGetsWinterTeaser() throws Exception {
        UUID user = UUID.randomUUID();
        parentSignsUp(user, true, null);
        service.sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.subject().startsWith("(광고) [Q-Story]") && m.html().contains("사전 신청을 시작해요.")
                        && m.html().contains("사전 신청 시, 1월 4일부터 4주 이용권을<br>할인가로") && !m.html().contains("사전 신청하러 가기")),
                argThat(images -> images.containsKey("welcome-winter-photo") && images.size() == 23), eq("qstoryai@gmail.com"));
    }

    @Test
    void marketingParentFromPresaleDayGetsWinterPresale() throws Exception {
        UUID user = UUID.randomUUID();
        parentSignsUp(user, true, null);
        at(OPENS, "team@example.com").sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.subject().startsWith("(광고) ") && m.html().contains("지금 사전 신청하면")
                        && m.html().contains("사전 신청하러 가기") && m.html().contains("49,900원")),
                anyMap(), any());
    }

    @Test
    void marketingParentGetsBasicAfterWinterEndsOrWhenNoEventRuns() throws Exception {
        UUID user = UUID.randomUUID();
        parentSignsUp(user, true, null);
        at(MailEventFixtures.WINTER_END, "t@example.com").sendWelcome(user);
        when(events.events()).thenReturn(List.of());
        service.sendWelcome(user);
        verify(sender, times(2)).send(eq("j@example.com"), argThat(m -> !m.subject().contains("광고") && !m.html().contains("모험대")),
                argThat(images -> images.size() == 15), any());
    }

    @Test
    void oldSavedContentStillLoadsAndDropsOldPromoKeys() throws Exception {
        UUID user = UUID.randomUUID();
        // #321 때 저장한 모양: 예전 promo* 칸이 있다. 이번 PR 앞 커밋의 winter* 칸도 버린다.
        parentSignsUp(user, true, "{\"greetingTitle\":\"저장한 인사\",\"promoEnabled\":true,\"promoTitle\":\"회원 전용 할인 혜택\","
                + "\"promoBody\":\"Q-Story 회원은 4주 이용권을 **할인된 가격으로**\",\"winterTitle\":\"옛 Winter 제목\"}");
        service.sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.html().contains("저장한 인사") && m.html().contains("겨울방학 그림책 모험대 1기")
                        && !m.html().contains("회원 전용 할인 혜택") && !m.html().contains("할인된 가격") && !m.html().contains("옛 Winter")),
                anyMap(), any());
    }

    @Test
    void nonMarketingParentGetsBasicEvenWhileEventRuns() throws Exception {
        UUID user = UUID.randomUUID();
        parentSignsUp(user, false, "{\"subject\":\"{이름}님 환영해요\"}");
        at(OPENS, "t@example.com").sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.subject().equals("지우님 환영해요") && !m.html().contains("할인") && !m.html().contains("수신 거부")
                        && !m.html().contains("모험대") && !m.html().contains("큐스토리 |")),
                argThat(images -> !images.containsKey("welcome-winter-photo") && images.size() == 15), any());
    }

    @Test
    void saveWelcomeValidatesAndStoresJson() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.saveWelcome(Map.of("buttonUrl", "javascript:alert(1)"), true))
                .hasMessageContaining("버튼 링크");
        assertThatThrownBy(() -> service.saveWelcome(Map.of("signature", " "), true)).hasMessageContaining("서명");
        verify(repository, never()).saveDesignedTemplate(any(), any(), any(), anyBoolean(), any());

        service.saveWelcome(Map.of("greetingTitle", "안녕하세요", "unknown", "x"), true);
        verify(repository).saveDesignedTemplate(eq(AdminMailService.WELCOME), eq(WelcomeContent.DEFAULTS.subject()),
                argThat(j -> j.contains("\"greetingTitle\":\"안녕하세요\"") && !j.contains("unknown")), eq(true), eq(manager.getId()));
    }

    @Test
    void previewInlinesImagesAsDataUrls() {
        when(access.requireManager()).thenReturn(manager);
        var preview = service.previewWelcome(Map.of(), null, null, true);
        assertThat(preview.subject()).startsWith("(광고)");
        assertThat(preview.event().code()).isEqualTo("winter-2027-1");
        assertThat(preview.event().phase()).isEqualTo(0);
        assertThat(preview.html()).doesNotContain("cid:").contains("data:image/png;base64,").contains("data:image/jpeg;base64,");
    }

    @Test
    void previewAndTestCanPickEventPhaseOrBasic() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        var open = service.previewWelcome(Map.of(), winter.id(), 1, false);
        assertThat(open.html()).contains("지금 사전 신청하면");
        assertThat(open.event().phaseName()).isEqualTo("사전 신청");
        var basic = service.previewWelcome(Map.of(), null, null, false);
        assertThat(basic.event()).isNull();
        assertThat(basic.subject()).doesNotContain("광고");
        assertThatThrownBy(() -> service.previewWelcome(Map.of(), winter.id(), 5, true)).hasMessageContaining("없는 단계");
        assertThatThrownBy(() -> service.previewWelcome(Map.of(), UUID.randomUUID(), 0, true)).hasMessageContaining("없는 이벤트");
        service.sendWelcomeTest(Map.of(), winter.id(), 1, false, TestTarget.TEAM);
        verify(sender).send(eq("team@example.com"), argThat(m -> m.subject().startsWith("(광고)") && m.html().contains("지금 사전 신청하면")),
                anyMap(), any());
    }

    @Test
    void welcomeTemplateTellsWhichEventMarketingSignupsGetNow() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.empty());
        assertThat(service.welcome().activeEventNow().phaseName()).isEqualTo("사전 신청 예고");
        assertThat(at(OPENS, "t@example.com").welcome().activeEventNow().phase()).isEqualTo(1);
        assertThat(at(MailEventFixtures.WINTER_END, "t@example.com").welcome().activeEventNow()).isNull();
    }

    private AdminMailService.EventInput input(String code) {
        return new AdminMailService.EventInput(code, winter.name(), true, winter.startsAt(), winter.endsAt(), winter.block(), winter.phases());
    }

    @Test
    void createEventValidatesAndRefusesDuplicateCode() {
        when(access.requireManager()).thenReturn(manager);
        assertThatThrownBy(() -> service.createEvent(input("Winter 1"))).hasMessageContaining("이벤트 코드");
        when(events.codeTaken("winter-2027-1", null)).thenReturn(true);
        assertThatThrownBy(() -> service.createEvent(input("winter-2027-1"))).hasMessageContaining("같은 코드");
        UUID id = UUID.randomUUID();
        when(events.insert(any(), eq(manager.getId()))).thenReturn(id);
        when(events.event(id)).thenReturn(Optional.of(winter));
        service.createEvent(input(" summer-2027-1 "));
        verify(events).insert(argThat(e -> e.code().equals("summer-2027-1") && e.phases().size() == 2), eq(manager.getId()));
    }

    @Test
    void updateAndToggleEvent() {
        when(access.requireManager()).thenReturn(manager);
        UUID missing = UUID.randomUUID();
        assertThatThrownBy(() -> service.updateEvent(missing, input("x-1"))).hasMessageContaining("없는 이벤트");
        when(events.update(eq(winter.id()), any(), eq(manager.getId()))).thenReturn(true);
        assertThat(service.updateEvent(winter.id(), input("winter-2027-1")).id()).isEqualTo(winter.id());
        assertThatThrownBy(() -> service.setEventEnabled(missing, false)).hasMessageContaining("없는 이벤트");
        when(events.setEnabled(winter.id(), false, manager.getId())).thenReturn(true);
        service.setEventEnabled(winter.id(), false);
        verify(events).setEnabled(winter.id(), false, manager.getId());
    }

    @Test
    void nonManagerCannotTouchEvents() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "no", 403));
        assertThatThrownBy(service::events).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.createEvent(input("a-1"))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.setEventEnabled(winter.id(), true)).isInstanceOf(ApiException.class);
        verify(events, never()).insert(any(), any());
        verify(events, never()).setEnabled(any(), anyBoolean(), any());
    }

    @Test
    void testMailGoesToMeByDefaultAndMasksAddress() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        var result = service.sendTest("제목", "본문", MailAudience.ALL, null, null);
        verify(sender).send(eq("ops@example.com"), any(), eq(Map.of()), isNull());
        assertThat(result.sentTo()).isEqualTo("o**@example.com");
    }

    @Test
    void testMailCanGoToTeamAddress() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        var campaign = service.sendTest("제목", "본문", MailAudience.ALL, null, TestTarget.TEAM);
        var welcome = service.sendWelcomeTest(Map.of(), null, null, false, TestTarget.TEAM);
        verify(sender, times(2)).send(eq("team@example.com"), any(), anyMap(), any());
        assertThat(campaign.sentTo()).isEqualTo("team@example.com");
        assertThat(welcome.sentTo()).isEqualTo("team@example.com");
    }

    @Test
    void teamTargetRefusedWhenNotConfigured() throws Exception {
        var noTeam = at(BEFORE, " ");
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        assertThatThrownBy(() -> noTeam.sendWelcomeTest(Map.of(), null, null, true, TestTarget.TEAM))
                .isInstanceOf(ApiException.class).hasMessageContaining("팀 메일");
        verify(sender, never()).send(any(), any(), anyMap(), any());
        assertThat(noTeam.audience().teamAddress()).isNull();
    }

    @Test
    void templateSavedByTrimmedNameAndReturnsList() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.savedTemplates()).thenReturn(List.of());
        service.saveTemplate("  12월 소식 ", MailAudience.MARKETING, " 겨울 동화 ", "본문");
        verify(repository).saveTemplateByName("12월 소식", MailAudience.MARKETING, "겨울 동화", "본문", manager.getId());
        verify(repository).savedTemplates();
    }

    @Test
    void templateNeedsNameAudienceAndValidMail() {
        when(access.requireManager()).thenReturn(manager);
        assertThatThrownBy(() -> service.saveTemplate(" ", MailAudience.ALL, "제목", "본문")).hasMessageContaining("이름");
        assertThatThrownBy(() -> service.saveTemplate("a".repeat(41), MailAudience.ALL, "제목", "본문")).hasMessageContaining("40자");
        assertThatThrownBy(() -> service.saveTemplate("소식", null, "제목", "본문")).hasMessageContaining("받는 사람");
        assertThatThrownBy(() -> service.saveTemplate("소식", MailAudience.ALL, "두\n줄", "본문")).hasMessageContaining("한 줄");
        verify(repository, never()).saveTemplateByName(any(), any(), any(), any(), any());
    }

    @Test
    void templateLimitAppliesOnlyToNewNames() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.savedTemplateCount()).thenReturn(AdminMailService.MAX_SAVED_TEMPLATES);
        assertThatThrownBy(() -> service.saveTemplate("새 틀", MailAudience.ALL, "제목", "본문")).hasMessageContaining("50개");
        when(repository.savedTemplateExists("있는 틀")).thenReturn(true);
        service.saveTemplate("있는 틀", MailAudience.ALL, "제목", "본문");
        verify(repository).saveTemplateByName(eq("있는 틀"), any(), any(), any(), any());
    }

    @Test
    void deletingMissingTemplateIsNotFound() {
        when(access.requireManager()).thenReturn(manager);
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> service.deleteTemplate(id)).isInstanceOf(ApiException.class).hasMessageContaining("이미 지워진");
        when(repository.deleteSavedTemplate(id)).thenReturn(true);
        service.deleteTemplate(id);
        verify(repository).savedTemplates();
    }

    @Test
    void nonManagerCannotTouchTemplates() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "no", 403));
        assertThatThrownBy(service::savedTemplates).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.saveTemplate("소식", MailAudience.ALL, "제목", "본문")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.deleteTemplate(UUID.randomUUID())).isInstanceOf(ApiException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void maskHidesLocalPart() {
        assertThat(AdminMailService.mask("ops@example.com")).isEqualTo("o**@example.com");
    }

    // ---- 올린 사진 ----

    private static final String KEY = "abcd2345";
    private static final AdminMailSender.Image PNG = new AdminMailSender.Image(new byte[] {1, 2, 3}, "image/png");

    @Test
    void campaignAttachesPhotosWrittenInBody() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        when(photos.files(any())).thenReturn(Map.of(KEY, PNG));

        service.sendTest("제목", "위 글\n[사진:" + KEY + " https://qstory.ai.kr]\n아래 글", MailAudience.ALL, null, null);

        verify(sender).send(eq("ops@example.com"),
                argThat(m -> m.html().contains("cid:photo-" + KEY) && m.html().contains("href=\"https://qstory.ai.kr\"")
                        && !m.text().contains("[사진")),
                argThat(inline -> inline.size() == 1 && inline.get("photo-" + KEY) == PNG), isNull());
    }

    @Test
    void campaignWithUnknownPhotoStopsBeforeSending() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        when(photos.files(any())).thenReturn(Map.of());
        when(repository.recipients(MailAudience.ALL)).thenReturn(TWO);

        assertThatThrownBy(() -> service.startCampaign("제목", "[사진:" + KEY + "]", MailAudience.ALL, null, 2))
                .isInstanceOf(ApiException.class).hasMessageContaining("없는 사진");
        verify(repository, never()).createCampaign(any(), any(), any(), anyBoolean(), anyInt(), any());
        verify(sender, never()).send(any(), any(), anyMap(), any());
    }

    @Test
    void malformedPhotoMarkIsRefused() {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        assertThatThrownBy(() -> service.sendTest("제목", "[사진:abc]", MailAudience.ALL, null, null))
                .isInstanceOf(ApiException.class).hasMessageContaining("모양이 틀렸어요");
        assertThatThrownBy(() -> service.saveWelcome(Map.of("intro", "[사진:" + KEY + " http://x.kr]"), false))
                .isInstanceOf(ApiException.class).hasMessageContaining("모양이 틀렸어요");
    }

    @Test
    void tooManyPhotoBytesRefused() {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        byte[] big = new byte[(int) AdminMailService.MAX_PHOTOS_PER_MAIL + 1];
        when(photos.files(any())).thenReturn(Map.of(KEY, new AdminMailSender.Image(big, "image/jpeg")));
        assertThatThrownBy(() -> service.sendTest("제목", "[사진:" + KEY + "]", MailAudience.ALL, null, null))
                .isInstanceOf(ApiException.class).hasMessageContaining("6MB");
    }

    @Test
    void welcomeSlotsCanSwapOrHideDefaultPictures() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        when(photos.files(any())).thenReturn(Map.of(KEY, PNG));

        var preview = service.previewWelcome(Map.of("heroImage", KEY, "reportImage", "none", "workImage2", "none"), null, null, false);
        assertThat(preview.html()).doesNotContain("cid:").contains("data:image/png;base64,AQID");

        service.sendWelcomeTest(Map.of("heroImage", KEY, "reportImage", "none"), null, null, false, TestTarget.TEAM);
        verify(sender).send(eq("team@example.com"), argThat(m -> m.html().contains("cid:photo-" + KEY)
                        && !m.html().contains("cid:welcome-hero") && !m.html().contains("cid:welcome-report-chat")),
                argThat(inline -> inline.containsKey("photo-" + KEY) && !inline.containsKey("welcome-hero")
                        && !inline.containsKey("welcome-report-chat") && inline.containsKey("welcome-footer-logo")), any());
    }

    @Test
    void welcomeSlotMustBeDefaultNoneOrKey() {
        when(access.requireManager()).thenReturn(manager);
        assertThatThrownBy(() -> service.saveWelcome(Map.of("heroImage", "https://x.kr/a.png"), false))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void uploadPhotoChecksTypeAndReadsSize() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(30, 20, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        when(photos.info(any())).thenAnswer(a -> Optional.of(
                new MailImageRepository.Info(a.getArgument(0), "포스터", "image/png", out.size(), 30, 20, Instant.now())));

        var info = service.uploadPhoto(new MockMultipartFile("file", "a.png", "image/png", out.toByteArray()), " 포스터 ");

        assertThat(info.key()).matches("[a-z0-9]{8}");
        verify(photos).insert(eq(info.key()), eq("포스터"), argThat(i -> i.contentType().equals("image/png")), eq(30), eq(20),
                eq(manager.getId()));
        assertThatThrownBy(() -> service.uploadPhoto(new MockMultipartFile("file", "a.webp", "image/webp", new byte[] {1}), null))
                .hasMessageContaining("WEBP");
        assertThatThrownBy(() -> service.uploadPhoto(new MockMultipartFile("file", "a.png", "image/png", new byte[] {1, 2}), null))
                .hasMessageContaining("깨져");
    }

    @Test
    void photoFileOnlyForManagersAndKnownKeys() {
        when(access.requireManager()).thenReturn(manager);
        when(photos.files(List.of(KEY))).thenReturn(Map.of(KEY, PNG));
        assertThat(service.photoFile(KEY)).isSameAs(PNG);
        assertThatThrownBy(() -> service.photoFile("zzzz9999")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.photoFile("../etc")).isInstanceOf(ApiException.class);
    }

    @Test
    void eventIconCanBeUploadedPhoto() {
        MailEvent.Block b = winter.block();
        MailEvent withPhoto = new MailEvent(null, "photo-icon", winter.name(), true, winter.startsAt(), winter.endsAt(),
                new MailEvent.Block(b.eyebrow(), b.title(), b.intro(), b.schedule(), b.outro(), KEY), winter.phases(), null, null);
        withPhoto.validate();
        String html = EventBlockRenderer.html(withPhoto.block(), withPhoto.phases().get(0), "가");
        assertThat(html).contains("cid:photo-" + KEY).doesNotContain("cid:welcome-winter-photo");
        assertThat(EventBlockRenderer.imageIds(withPhoto.block(), withPhoto.phases().get(0))).doesNotContain("winter-photo");
    }
}
