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
    private final SystemMailAdminService service = new SystemMailAdminService(access, repository,
            new SystemMailTemplates(repository), mailer, "team@example.com");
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
        var article = items.stream().filter(i -> i.key().equals(SystemMail.REPORTER_ARTICLE.key())).findFirst().orElseThrow();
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

        service.save(SystemMail.REPORTER_ARTICLE.key(), "기사", "{기자} 기사", null);
        verify(repository).saveTemplate(SystemMail.REPORTER_ARTICLE.key(), "기사", "{기자} 기사", true, null, null, manager.getId());
    }

    @Test
    void previewRendersHtmlWithSamplesAndReportsProblems() {
        var p = service.preview(SystemMail.WINTER_PREREG_CONFIRMED.key(), "제목", null, Map.of("thanks", "{이메일}님 고마워요"));
        assertThat(p.html()).contains("parent@example.com님 고마워요").contains("data:image/jpeg;base64,").doesNotContain("cid:");
        assertThat(p.text()).contains("parent@example.com님 고마워요");
        assertThat(p.problem()).isNull();

        var bad = service.preview(SystemMail.WINTER_PREREG_CONFIRMED.key(), "제목", null, Map.of("thanks", ""));
        assertThat(bad.problem()).contains("인사 제목");

        var reset = service.preview(SystemMail.PASSWORD_RESET.key(), "재설정", null, Map.of("button", "비밀번호 바꾸기"));
        assertThat(reset.problem()).isNull();
        assertThat(reset.html()).contains(">비밀번호 바꾸기<").contains("href=\"https://demo.qstory.ai.kr/reset-password?token=example\"")
                .doesNotContain("cid:");
        assertThat(reset.text()).contains("https://demo.qstory.ai.kr/reset-password");

        var text = service.preview(SystemMail.REPORTER_ARTICLE.key(), "기사", "{기자} 기사", null);
        assertThat(text.html()).isNull();
        assertThat(text.text()).contains("서윤 기자 기사");
    }

    @Test
    void testMailForHtmlKindGoesAsHtml() throws Exception {
        when(mailer.available()).thenReturn(true);
        service.sendTest(SystemMail.WINTER_PREREG_CODE.key(), "코드 {코드}", null, Map.of(), TestTarget.TEAM);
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
}
