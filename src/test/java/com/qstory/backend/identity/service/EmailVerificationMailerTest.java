package com.qstory.backend.identity.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.adminmail.AdminMailRepository;
import com.qstory.backend.adminmail.SystemMailTemplates;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

class EmailVerificationMailerTest {

    @SuppressWarnings("unchecked")
    private MimeMessage sendConfirmed(String webBaseUrl) throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(sender);
        AdminMailRepository repo = mock(AdminMailRepository.class);
        when(repo.template(anyString())).thenReturn(Optional.empty());

        EmailVerificationMailer mailer = new EmailVerificationMailer(provider, new SystemMailTemplates(repo),
                "smtp.test", "noreply@qstory.test", "", webBaseUrl);
        mailer.sendWinterPreregConfirmed("parent@example.com", true);

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        return sent.getValue();
    }

    @Test
    void winterPreregConfirmedLinksToWinterPage() throws Exception {
        MimeMessage message = sendConfirmed("https://demo.qstory.ai.kr");
        String body = (String) message.getContent();
        assertThat(body).contains("신청 내역 보기: https://demo.qstory.ai.kr/winter\n")
                .contains("신청 이메일: parent@example.com");
    }

    @Test
    void winterPreregLinkFollowsWebBaseUrl() throws Exception {
        String body = (String) sendConfirmed("https://dev.qstory.ai.kr/").getContent();
        assertThat(body).contains("신청 내역 보기: https://dev.qstory.ai.kr/winter\n");
    }
}
