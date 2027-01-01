package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.EmailVerificationMailer;
import com.qstory.backend.identity.service.QaAccessService;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class SystemMailAdminServiceTest {

    private final QaAccessService access = mock(QaAccessService.class);
    private final AdminMailRepository repository = mock(AdminMailRepository.class);
    private final EmailVerificationMailer mailer = mock(EmailVerificationMailer.class);
    private final AdminMailService campaigns = mock(AdminMailService.class);
    private final SystemMailAdminService service = new SystemMailAdminService(access, repository,
            new SystemMailTemplates(repository), mailer, campaigns, "team@example.com", "https://web.example/");
    private final AppUser manager = AppUser.builder().id(UUID.randomUUID()).role(Role.STAFF).displayName("운영")
            .email("ops@example.com").build();

    @BeforeEach
    void setUp() {
        when(access.requireManager()).thenReturn(manager);
        when(repository.template(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void listGivesSlotsOnlyForHtmlMails() {
        var items = service.list();
        var code = items.stream().filter(i -> i.key().equals(SystemMail.EMAIL_VERIFICATION.key())).findFirst().orElseThrow();
        assertThat(code.html()).isTrue();
        assertThat(code.slots()).extracting(SystemMailAdminService.SlotItem::name)
                .containsExactly("preheader", "title", "guide", "code", "validity", "notice", "footer");
        assertThat(code.slots().get(1).multiline()).isTrue();
        assertThat(code.slots().get(1).value()).isEqualTo(code.slots().get(1).defaultValue());
        var reset = items.stream().filter(i -> i.key().equals(SystemMail.PASSWORD_RESET.key())).findFirst().orElseThrow();
        assertThat(reset.html()).isTrue();
        assertThat(reset.slots()).extracting(SystemMailAdminService.SlotItem::name)
                .containsExactly("preheader", "title", "guide", "button", "validity", "fallback", "notice", "footer");
        var article = items.stream().filter(i -> i.key().equals(SystemMail.ACTIVITY_REPORT.key())).findFirst().orElseThrow();
        assertThat(article.html()).isFalse();
        assertThat(article.slots()).isEmpty();
    }

    @Test
    void saveStoresOnlyChangedSlotsAsJson() {
        service.save(SystemMail.EMAIL_VERIFICATION.key(), " 제목 {코드} ", "무시", Map.of("guide", "새 안내", "code", "{코드}"));
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(repository).saveDesignedTemplate(eq(SystemMail.EMAIL_VERIFICATION.key()), eq("제목 {코드}"), json.capture(),
                eq(true), eq(manager.getId()));
        assertThat(json.getValue()).isEqualTo("{\"slots\":{\"guide\":\"새 안내\"}}");
        assertThat(SystemMailTemplates.readSlots(json.getValue()).get("guide")).isEqualTo("새 안내");
    }

    @Test
    void saveRejectsMissingCodeAndTextMailStillUsesBody() {
        assertThatThrownBy(() -> service.save(SystemMail.EMAIL_VERIFICATION.key(), "제목 {코드}", null, Map.of("code", "번호")))
                .isInstanceOf(ApiException.class).hasMessageContaining("{코드}");
        verify(repository, never()).saveDesignedTemplate(any(), any(), any(), eq(true), any());

        assertThatThrownBy(() -> service.save(SystemMail.PASSWORD_RESET.key(), "재설정", null, Map.of("fallback", "주소 없음")))
                .isInstanceOf(ApiException.class).hasMessageContaining("{링크}");

        assertThatThrownBy(() -> service.save(SystemMail.ACTIVITY_REPORT.key(), "리포트", "{아이} 리포트", null))
                .isInstanceOf(ApiException.class).hasMessageContaining("{링크}");
        service.save(SystemMail.ACTIVITY_REPORT.key(), "리포트", "{아이} 리포트 {링크}", null);
        verify(repository).saveTemplate(SystemMail.ACTIVITY_REPORT.key(), "리포트", "{아이} 리포트 {링크}", true, null, null, manager.getId());
    }

    @Test
    void previewRendersHtmlWithSamplesAndReportsProblems() {
        var p = service.preview(SystemMail.WINTER_PREREG_CONFIRMED.key(), "제목", null, Map.of("thanks", "{이메일}님 고마워요"), null);
        assertThat(p.html()).contains("parent@example.com님 고마워요").contains("data:image/jpeg;base64,").doesNotContain("cid:");
        assertThat(p.text()).contains("parent@example.com님 고마워요");
        assertThat(p.problem()).isNull();

        var bad = service.preview(SystemMail.WINTER_PREREG_CONFIRMED.key(), "제목", null, Map.of("thanks", ""), null);
        assertThat(bad.problem()).contains("인사 제목");

        var reset = service.preview(SystemMail.PASSWORD_RESET.key(), "재설정", null, Map.of("button", "비밀번호 바꾸기"), null);
        assertThat(reset.problem()).isNull();
        assertThat(reset.html()).contains(">비밀번호 바꾸기<").contains("href=\"https://demo.qstory.ai.kr/reset-password?token=example\"")
                .doesNotContain("cid:");
        assertThat(reset.text()).contains("https://demo.qstory.ai.kr/reset-password");

        var text = service.preview(SystemMail.ACTIVITY_REPORT.key(), "리포트", "{아이} 리포트 {링크}", null, null);
        assertThat(text.html()).isNull();
        assertThat(text.text()).contains("서윤 어린이 리포트 https://demo.qstory.ai.kr/reports");
    }

    @Test
    void testMailForHtmlKindGoesAsHtml() throws Exception {
        when(mailer.available()).thenReturn(true);
        service.sendTest(SystemMail.WINTER_PREREG_CODE.key(), "코드 {코드}", null, Map.of(), TestTarget.TEAM, null);
        ArgumentCaptor<SystemMailHtml.Rendered> html = ArgumentCaptor.forClass(SystemMailHtml.Rendered.class);
        verify(mailer).sendHtml(eq("team@example.com"), eq("[시험] 코드 123456"), startsWith("그림책 모험대 사전 신청"), html.capture());
        assertThat(html.getValue().html()).contains(">123456<");
        verify(mailer, never()).sendPlain(any(), any(), any());
    }

    @Test
    void storedRowShowsAsCustomized() {
        when(repository.template(SystemMail.EMAIL_VERIFICATION.key())).thenReturn(Optional.of(new AdminMailRepository.Template(
                "제목 {코드}", "", true, null, null, Instant.parse("2026-12-28T00:00:00Z"), "{\"slots\":{\"guide\":\"새 안내\"}}")));
        var item = service.list().stream().filter(i -> i.key().equals(SystemMail.EMAIL_VERIFICATION.key())).findFirst().orElseThrow();
        assertThat(item.customized()).isTrue();
        assertThat(item.slots()).filteredOn(s -> s.name().equals("guide")).first()
                .extracting(SystemMailAdminService.SlotItem::value).isEqualTo("새 안내");
        assertThat(item.body()).contains("새 안내");
    }

    @Test
    void guidePreviewUsesProductPriceAndAdPrefix() {
        var basic = service.preview(SystemMail.WINTER_PURCHASE_GUIDE.key(), "할인가로 구매하세요", null, Map.of(), "BASIC");
        assertThat(basic.subject()).isEqualTo("(광고) 할인가로 구매하세요");
        assertThat(basic.html()).contains("4주 기본형").contains("19,900원").doesNotContain("49,900원");
        assertThat(basic.text()).contains("수신 거부").contains("https://web.example/winter?view=me")
                .contains(AdminMailRenderer.SENDER_LINE);
        var premium = service.preview(SystemMail.WINTER_PURCHASE_GUIDE.key(), "할인가로 구매하세요", null, Map.of(), "PREMIUM");
        assertThat(premium.html()).contains("4주 프리미엄").contains("49,900원").contains("맞춤 PDF");
        var none = service.preview(SystemMail.WINTER_PURCHASE_GUIDE.key(), "할인가로 구매하세요", null, Map.of(), null);
        assertThat(none.html()).contains("19,900원").contains("49,900원");
    }

    @Test
    void orderPaidPreviewShowsBookOnlyForPremium() {
        var premium = service.preview(SystemMail.WINTER_ORDER_PAID.key(), "열렸어요", null, Map.of(), "PREMIUM");
        assertThat(premium.html()).contains("실물 모험책").contains("지우 · 1권").contains("49,900원");
        var basic = service.preview(SystemMail.WINTER_ORDER_PAID.key(), "열렸어요", null, Map.of(), "BASIC");
        assertThat(basic.html()).doesNotContain("지우 · 1권").doesNotContain("실물 모험책 배송");
        assertThat(basic.text()).doesNotContain("실물 모험책:");
    }

    @Test
    void guideAudienceCountsByProduct() {
        when(repository.winterPreregPurchaseRecipients()).thenReturn(java.util.List.of(
                new AdminMailRepository.PreregRecipient("a@x.com", "BASIC"),
                new AdminMailRepository.PreregRecipient("b@x.com", "PREMIUM"),
                new AdminMailRepository.PreregRecipient("c@x.com", "UNDECIDED"),
                new AdminMailRepository.PreregRecipient("d@x.com", null)));
        var a = service.guideAudience(SystemMail.WINTER_PURCHASE_GUIDE.key());
        assertThat(a).isEqualTo(new SystemMailAdminService.GuideAudience(4, 1, 1, 2));
        assertThatThrownBy(() -> service.guideAudience(SystemMail.WINTER_ORDER_PAID.key())).isInstanceOf(ApiException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendGuideRendersEachProductOnceWithItsPrice() {
        when(repository.winterPreregPurchaseRecipients()).thenReturn(java.util.List.of(
                new AdminMailRepository.PreregRecipient("a@x.com", "BASIC"),
                new AdminMailRepository.PreregRecipient("b@x.com", "PREMIUM"),
                new AdminMailRepository.PreregRecipient("c@x.com", "BASIC")));
        service.sendGuide(SystemMail.WINTER_PURCHASE_GUIDE.key(), 3);
        ArgumentCaptor<java.util.List<AdminMailService.Prepared>> mails = ArgumentCaptor.forClass(java.util.List.class);
        verify(campaigns).startPrepared(eq(MailAudience.WINTER_PREREG_PURCHASE), startsWith("(광고) "), anyString(),
                mails.capture(), eq(3), eq(manager.getId()));
        var list = mails.getValue();
        assertThat(list).extracting(AdminMailService.Prepared::email).containsExactly("a@x.com", "b@x.com", "c@x.com");
        assertThat(list.get(0).mail()).isEqualTo(list.get(2).mail());
        assertThat(list.get(0).mail().html()).contains("https://web.example/winter?view=me")
                .doesNotContain(SystemMailAdminService.OPT_OUT_PLACEHOLDER);
        assertThat(list.get(0).mail().html()).contains("19,900원").contains("https://web.example/winter?step=buy");
        assertThat(list.get(1).mail().html()).contains("49,900원");
        assertThat(list.get(0).inline()).containsKey("system-purchase-guide-header");
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendGuidePutsASignedOptOutLinkPerRecipient() {
        java.time.Clock clock = java.time.Clock.fixed(java.time.Instant.parse("2027-01-04T00:00:00Z"), java.time.ZoneOffset.UTC);
        com.qstory.backend.mailoptout.MailOptOut optOut =
                new com.qstory.backend.mailoptout.MailOptOut("secret", "https://web.example", clock);
        service.setOptOut(optOut);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        when(repository.winterPreregPurchaseRecipients()).thenReturn(java.util.List.of(
                new AdminMailRepository.PreregRecipient(a, "a@x.com", "BASIC"),
                new AdminMailRepository.PreregRecipient(b, "b@x.com", "BASIC")));
        service.sendGuide(SystemMail.WINTER_PURCHASE_GUIDE.key(), 2);
        ArgumentCaptor<java.util.List<AdminMailService.Prepared>> mails = ArgumentCaptor.forClass(java.util.List.class);
        verify(campaigns).startPrepared(eq(MailAudience.WINTER_PREREG_PURCHASE), startsWith("(광고) "), anyString(),
                mails.capture(), eq(2), eq(manager.getId()));
        var list = mails.getValue();
        for (int i = 0; i < 2; i++) {
            var mail = list.get(i).mail();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("https://web\\.example/mail/unsubscribe\\?t=([A-Za-z0-9_.-]+)")
                    .matcher(mail.html());
            assertThat(m.find()).isTrue();
            assertThat(optOut.verify(m.group(1), com.qstory.backend.mailoptout.MailOptOut.Purpose.PREREG_MAIL))
                    .contains(i == 0 ? a : b);
            assertThat(mail.text()).contains(m.group()).doesNotContain(SystemMailAdminService.OPT_OUT_PLACEHOLDER);
        }
    }

    @Test
    void sendGuideOnlyOnce() {
        when(repository.campaignSent(MailAudience.WINTER_PREREG_PURCHASE)).thenReturn(true);
        assertThatThrownBy(() -> service.sendGuide(SystemMail.WINTER_PURCHASE_GUIDE.key(), 3))
                .isInstanceOf(ApiException.class).hasMessageContaining("이미 보냈어요");
        verifyNoInteractions(campaigns);
    }

    @Test
    void automaticGuideUsesCurrentCountAndNoManager() {
        when(repository.winterPreregPurchaseRecipients()).thenReturn(java.util.List.of(
                new AdminMailRepository.PreregRecipient("a@x.com", "BASIC"),
                new AdminMailRepository.PreregRecipient("b@x.com", null)));
        service.sendGuideAutomatically();
        verify(campaigns).startPrepared(eq(MailAudience.WINTER_PREREG_PURCHASE), startsWith("(광고) "), anyString(),
                org.mockito.ArgumentMatchers.argThat(l -> l.size() == 2), eq(2), org.mockito.ArgumentMatchers.isNull());
        verifyNoInteractions(access);
    }

    @Test
    void automaticGuideSkipsQuietlyWhenAlreadySent() {
        when(repository.campaignSent(MailAudience.WINTER_PREREG_PURCHASE)).thenReturn(true);
        assertThat(service.sendGuideAutomatically()).isNull();
        verifyNoInteractions(campaigns);
    }
}
