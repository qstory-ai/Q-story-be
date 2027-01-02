package com.qstory.backend.identity.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.adminmail.AdminMailRepository;
import com.qstory.backend.adminmail.MailSendLog;
import com.qstory.backend.adminmail.SystemMailTemplates;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

class EmailVerificationMailerTest {

    private interface Send {
        void to(EmailVerificationMailer mailer) throws Exception;
    }

    /** 보낸 메일을 바이트로 썼다가 다시 읽어 실제로 나가는 모양 그대로 본다. */
    @SuppressWarnings("unchecked")
    private Parts send(String webBaseUrl, Send send) throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        Session session = Session.getInstance(new Properties());
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(session));
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(sender);
        AdminMailRepository repo = mock(AdminMailRepository.class);
        when(repo.template(anyString())).thenReturn(Optional.empty());

        EmailVerificationMailer mailer = new EmailVerificationMailer(provider, new SystemMailTemplates(repo),
                "smtp.test", "noreply@qstory.test", "", webBaseUrl);
        send.to(mailer);

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        MimeMessage message = sent.getValue();
        message.saveChanges();
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        message.writeTo(raw);
        MimeMessage parsed = new MimeMessage(session, new ByteArrayInputStream(raw.toByteArray()));
        Parts parts = new Parts(parsed.getSubject());
        parts.collect(parsed);
        return parts;
    }

    private static final class Parts {
        final String subject;
        String text;
        String html;
        final List<String> inlineIds = new ArrayList<>();

        Parts(String subject) {
            this.subject = subject;
        }

        void collect(Part part) throws Exception {
            if (part.isMimeType("multipart/*")) {
                Multipart mp = (Multipart) part.getContent();
                for (int i = 0; i < mp.getCount(); i++) collect(mp.getBodyPart(i));
            } else if (part.isMimeType("text/plain")) {
                text = (String) part.getContent();
            } else if (part.isMimeType("text/html")) {
                html = (String) part.getContent();
            } else if (part instanceof BodyPart bp && bp.getHeader("Content-ID") != null) {
                inlineIds.add(bp.getHeader("Content-ID")[0]);
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void everySentMailIsRecordedWithItsSubject() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(sender);
        AdminMailRepository repo = mock(AdminMailRepository.class);
        when(repo.template(anyString())).thenReturn(Optional.empty());
        EmailVerificationMailer mailer = new EmailVerificationMailer(provider, new SystemMailTemplates(repo),
                "smtp.test", "noreply@qstory.test", "", "https://demo.qstory.ai.kr");
        MailSendLog log = mock(MailSendLog.class);
        mailer.setSendLog(log);

        mailer.sendPlain("parent@example.com", "입금이 확인됐어요", "본문");

        verify(log).record("parent@example.com", "입금이 확인됐어요", null);
    }

    @Test
    void winterPreregConfirmedLinksToTheHistoryView() throws Exception {
        Parts mail = send("https://demo.qstory.ai.kr", m -> m.sendWinterPreregConfirmed("parent@example.com", "BASIC", true, true));
        assertThat(mail.text).contains("신청 내역 보기: https://demo.qstory.ai.kr/winter?view=me\n")
                .contains("신청 이메일: parent@example.com");
        assertThat(mail.html).contains("href=\"https://demo.qstory.ai.kr/winter?view=me\"")
                .contains("parent@example.com").contains("안내 메일 설정 바꾸기").contains("사전 신청 취소");
    }

    @Test
    void guestPreregConfirmedLinksToTheGuestLookup() throws Exception {
        Parts mail = send("https://demo.qstory.ai.kr", m -> m.sendWinterPreregConfirmed("guest@example.com", "BASIC", true, false));
        assertThat(mail.text).contains("신청 내역 보기: https://demo.qstory.ai.kr/winter?view=find\n")
                .doesNotContain("view=me");
        assertThat(mail.html).contains("href=\"https://demo.qstory.ai.kr/winter?view=find\"").doesNotContain("view=me");
    }

    @Test
    void winterPreregLinkFollowsWebBaseUrl() throws Exception {
        Parts mail = send("https://dev.qstory.ai.kr/", m -> m.sendWinterPreregConfirmed("parent@example.com", null, false, true));
        assertThat(mail.text).contains("신청 내역 보기: https://dev.qstory.ai.kr/winter?view=me\n");
        assertThat(mail.html).contains("https://dev.qstory.ai.kr/winter?view=me");
    }

    @Test
    void winterPreregConfirmedIsMultipartWithTextHtmlAndInlineImages() throws Exception {
        Parts mail = send("https://demo.qstory.ai.kr", m -> m.sendWinterPreregConfirmed("parent@example.com", "PREMIUM", false, true));
        assertThat(mail.subject).isEqualTo("[큐스토리] 겨울방학 그림책 모험대 1기 사전신청이 완료됐어요");
        assertThat(mail.text).isNotBlank();
        assertThat(mail.html).contains("cid:system-prereg-header").contains("맞춤 PDF · 실물책 1권")
                .contains("49,900원").doesNotContain("19,900").doesNotContain("16,900");
        assertThat(mail.inlineIds).containsExactlyInAnyOrder("<system-prereg-header>", "<system-wave-sky>",
                "<system-prereg-village>", "<system-footer-logo>");
    }

    @Test
    void signupCodeMailCarriesTheCodeInBothParts() throws Exception {
        Parts mail = send("https://demo.qstory.ai.kr", m -> m.send("parent@example.com", "482913", 10));
        assertThat(mail.subject).isEqualTo("[큐스토리] 이메일 인증 코드 482913");
        assertThat(mail.text).contains("인증 코드: 482913");
        assertThat(mail.html).contains(">482913<").contains("Q-Story 회원가입").contains("10분 안에 입력해 주세요");
        assertThat(mail.inlineIds).containsExactly("<system-logo>");
    }

    @Test
    void winterPreregCodeMailUsesItsOwnTitle() throws Exception {
        Parts mail = send("https://demo.qstory.ai.kr", m -> m.sendWinterPreregCode("guest@b.co", "105277", 15));
        assertThat(mail.text).contains("인증 코드: 105277");
        assertThat(mail.html).contains(">105277<").contains("그림책 모험대 사전 신청").contains("15분 안에 입력해 주세요")
                .doesNotContain("Q-Story 회원가입");
    }
}
