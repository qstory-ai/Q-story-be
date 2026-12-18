package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.QaAccessService;
import java.util.List;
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
    private final AdminMailService service = new AdminMailService(access, repository, sender, executor);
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

    @Test
    void welcomeSkippedWhenTemplateOff() throws Exception {
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(
                new AdminMailRepository.Template("환영", "본문", false, null, null, java.time.Instant.now())));
        service.sendWelcome(UUID.randomUUID());
        verify(sender, never()).send(any(), any(), any());
    }

    @Test
    void welcomeSentWithServiceFooterWhenOn() throws Exception {
        UUID user = UUID.randomUUID();
        when(sender.available()).thenReturn(true);
        when(repository.template(AdminMailService.WELCOME)).thenReturn(Optional.of(
                new AdminMailRepository.Template("가입을 환영해요", "{이름}님 반가워요", true, null, null, java.time.Instant.now())));
        when(repository.customer(user)).thenReturn(Optional.of(new AdminMailRepository.Recipient("지우", "j@example.com")));
        service.sendWelcome(user);
        verify(sender).send(eq("j@example.com"),
                argThat(m -> m.subject().equals("가입을 환영해요") && m.text().startsWith("지우님 반가워요")), isNull());
    }

    @Test
    void maskHidesLocalPart() {
        assertThat(AdminMailService.mask("ops@example.com")).isEqualTo("o**@example.com");
    }
}
