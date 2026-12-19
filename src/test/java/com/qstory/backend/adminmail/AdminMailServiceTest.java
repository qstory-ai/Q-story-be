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
import java.time.OffsetDateTime;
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
    private final AdminMailSender sender = mock(AdminMailSender.class);
    private final Executor executor = Runnable::run;
    /** 기본 기준일 2026-12-28 00:00 서울. 기본 서비스는 그 전날(12-27 12:00 서울)에 있다. */
    private static final Instant OPENS = OffsetDateTime.parse(AdminMailService.DEFAULT_PRESALE_OPENS_AT).toInstant();
    private static final Instant BEFORE = OffsetDateTime.parse("2026-12-27T12:00:00+09:00").toInstant();
    private final AdminMailService service = at(BEFORE, "team@example.com");

    private AdminMailService at(Instant now, String team) {
        return new AdminMailService(access, repository, sender, executor, new ObjectMapper(), team, OPENS,
                Clock.fixed(now, ZoneOffset.UTC));
    }
    private final AppUser manager = AppUser.builder().id(UUID.randomUUID()).role(Role.STAFF).displayName("운영").email("ops@example.com").build();

    private static final List<AdminMailRepository.Recipient> TWO = List.of(
            new AdminMailRepository.Recipient("가", "a@example.com"), new AdminMailRepository.Recipient("나", "b@example.com"));

    @Test
    void nonManagerCannotSeeAudience() {
        when(access.requireManager()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "no", 403));
        assertThatThrownBy(service::audience).isInstanceOf(ApiException.class);
        verifyNoInteractions(repository);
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
        doThrow(new RuntimeException("smtp")).when(sender).send(eq("b@example.com"), any(), any());

        var started = service.startCampaign("소식", "{이름}님", MailAudience.MARKETING, null, 2);

        assertThat(started.recipientCount()).isEqualTo(2);
        verify(sender).send(eq("a@example.com"), argThat(m -> m.subject().equals("(광고) 소식") && m.text().startsWith("가님")), isNull());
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

    @Test
    void marketingParentBeforePresaleGetsVariantOne() throws Exception {
        UUID user = UUID.randomUUID();
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(welcomeRow(true, null)));
        when(repository.welcomeRecipient(user)).thenReturn(Optional.of(
                new AdminMailRepository.WelcomeRecipient("지우", "j@example.com", "PARENT", true)));
        service.sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.subject().startsWith("(광고) [Q-Story]") && m.html().contains("12월 28일, 회원 홈에서 사전 신청을 시작해요.")
                        && !m.html().contains("4주 프로그램과 할인 혜택 보기")),
                argThat(images -> images.containsKey("welcome-snow") && images.size() == 10), eq("qstoryai@gmail.com"));
    }

    @Test
    void marketingParentFromPresaleDayGetsVariantTwo() throws Exception {
        UUID user = UUID.randomUUID();
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(welcomeRow(true, null)));
        when(repository.welcomeRecipient(user)).thenReturn(Optional.of(
                new AdminMailRepository.WelcomeRecipient("지우", "j@example.com", "PARENT", true)));
        at(OPENS, "team@example.com").sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.subject().startsWith("(광고) ") && m.html().contains("1월 3일까지 사전 신청을 받아요.")
                        && m.html().contains("4주 프로그램과 할인 혜택 보기")),
                anyMap(), any());
    }

    @Test
    void winterOffSendsBasicEvenToMarketingParent() throws Exception {
        UUID user = UUID.randomUUID();
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(welcomeRow(true, "{\"winterEnabled\":false}")));
        when(repository.welcomeRecipient(user)).thenReturn(Optional.of(
                new AdminMailRepository.WelcomeRecipient("지우", "j@example.com", "PARENT", true)));
        service.sendWelcome(user);
        verify(sender).send(eq("j@example.com"), argThat(m -> !m.subject().contains("광고") && !m.html().contains("모험대")),
                argThat(images -> images.size() == 9), any());
    }

    @Test
    void oldSavedContentStillLoadsAndDropsOldPromoKeys() throws Exception {
        UUID user = UUID.randomUUID();
        when(sender.available()).thenReturn(true);
        // #321 때 저장한 모양: 예전 promo* 칸이 있고 winter* 칸은 없다.
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(welcomeRow(true,
                "{\"greetingTitle\":\"저장한 인사\",\"promoEnabled\":true,\"promoTitle\":\"회원 전용 할인 혜택\","
                        + "\"promoBody\":\"Q-Story 회원은 4주 이용권을 **할인된 가격으로**\"}")));
        when(repository.welcomeRecipient(user)).thenReturn(Optional.of(
                new AdminMailRepository.WelcomeRecipient("지우", "j@example.com", "PARENT", true)));
        service.sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.html().contains("저장한 인사") && m.html().contains("겨울방학 그림책 모험대 1기")
                        && !m.html().contains("회원 전용 할인 혜택") && !m.html().contains("4주 이용권")),
                anyMap(), any());
    }

    @Test
    void nonMarketingParentGetsServiceVersionWithoutPromo() throws Exception {
        UUID user = UUID.randomUUID();
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(
                welcomeRow(true, "{\"subject\":\"{이름}님 환영해요\",\"winterEnabled\":true}")));
        when(repository.welcomeRecipient(user)).thenReturn(Optional.of(
                new AdminMailRepository.WelcomeRecipient("지우", "j@example.com", "PARENT", false)));
        service.sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.subject().equals("지우님 환영해요") && !m.html().contains("할인") && !m.html().contains("수신 거부")
                        && !m.html().contains("모험대") && !m.html().contains("큐스토리 |")),
                argThat(images -> !images.containsKey("welcome-snow") && images.size() == 9), any());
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
        var preview = service.previewWelcome(Map.of(), null, true);
        assertThat(preview.subject()).startsWith("(광고)");
        assertThat(preview.variant()).isEqualTo(WelcomeVariant.BEFORE_PRESALE);
        assertThat(preview.html()).doesNotContain("cid:").contains("data:image/png;base64,").contains("data:image/jpeg;base64,");
    }

    @Test
    void previewAndTestCanPickAnyVariant() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        assertThat(service.previewWelcome(Map.of(), WelcomeVariant.PRESALE_OPEN, false).html()).contains("1월 3일까지");
        var basic = service.previewWelcome(Map.of(), WelcomeVariant.BASIC, true);
        assertThat(basic.variant()).isEqualTo(WelcomeVariant.BASIC);
        assertThat(basic.subject()).doesNotContain("광고");
        service.sendWelcomeTest(Map.of(), WelcomeVariant.PRESALE_OPEN, false, TestTarget.TEAM);
        verify(sender).send(eq("team@example.com"), argThat(m -> m.subject().startsWith("(광고)") && m.html().contains("1월 3일까지")),
                anyMap(), any());
    }

    @Test
    void welcomeTemplateTellsWhichVariantMarketingSignupsGetNow() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.empty());
        var before = service.welcome();
        assertThat(before.presaleOpensAt()).isEqualTo(OPENS);
        assertThat(before.marketingVariantNow()).isEqualTo(WelcomeVariant.BEFORE_PRESALE);
        assertThat(at(OPENS, "t@example.com").welcome().marketingVariantNow()).isEqualTo(WelcomeVariant.PRESALE_OPEN);
    }

    @Test
    void testMailGoesToMeByDefaultAndMasksAddress() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        var result = service.sendTest("제목", "본문", MailAudience.ALL, null, null);
        verify(sender).send(eq("ops@example.com"), any(), isNull());
        assertThat(result.sentTo()).isEqualTo("o**@example.com");
    }

    @Test
    void testMailCanGoToTeamAddress() throws Exception {
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        var campaign = service.sendTest("제목", "본문", MailAudience.ALL, null, TestTarget.TEAM);
        var welcome = service.sendWelcomeTest(Map.of(), null, false, TestTarget.TEAM);
        verify(sender).send(eq("team@example.com"), any(), isNull());
        verify(sender).send(eq("team@example.com"), any(), anyMap(), any());
        assertThat(campaign.sentTo()).isEqualTo("team@example.com");
        assertThat(welcome.sentTo()).isEqualTo("team@example.com");
    }

    @Test
    void teamTargetRefusedWhenNotConfigured() throws Exception {
        var noTeam = at(BEFORE, " ");
        when(access.requireManager()).thenReturn(manager);
        when(sender.available()).thenReturn(true);
        assertThatThrownBy(() -> noTeam.sendWelcomeTest(Map.of(), null, true, TestTarget.TEAM))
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
}
