package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

class MailSendLogTest {

    @SuppressWarnings("unchecked")
    private static AdminMailSender sender(JavaMailSender mail, MailSendLog log) {
        when(mail.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(mail);
        AdminMailSender sender = new AdminMailSender(provider, "smtp.test", "noreply@qstory.test", "");
        sender.setSendLog(log);
        return sender;
    }

    private static AdminMailRenderer.Rendered mail(String subject) {
        return new AdminMailRenderer.Rendered(subject, "본문", "<p>본문</p>");
    }

    @Test
    void sentMailIsRecordedWithSubject() throws Exception {
        MailSendLog log = mock(MailSendLog.class);
        sender(mock(JavaMailSender.class), log).send("Parent@Example.test", mail("가입을 환영해요"), Map.of(), null);
        verify(log).record("Parent@Example.test", "가입을 환영해요", null);
    }

    @Test
    void failedMailIsRecordedAndStillThrows() {
        JavaMailSender mail = mock(JavaMailSender.class);
        doThrow(new MailSendException("down")).when(mail).send(any(MimeMessage.class));
        MailSendLog log = mock(MailSendLog.class);
        AdminMailSender sender = sender(mail, log);
        assertThatThrownBy(() -> sender.send("a@example.test", mail("안내"), Map.of(), null)).isInstanceOf(MailSendException.class);
        verify(log).record(eq("a@example.test"), eq("안내"), any(MailSendException.class));
    }

    @Test
    void recordStoresLowercaseLookupKeyAndNotTheAddress() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        new MailSendLog(jdbc).record(" Parent@Example.test ", "제목", null);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), eq("parent@example.test"), eq("parent@example.test"), eq("제목"), eq("SENT"), isNull());
        // 주소는 계정·신청을 찾는 데만 쓰고 칸으로 넣지 않는다.
        assertThat(sql.getValue()).contains("insert into public.mail_send_log (user_id, prereg_id, subject, status, error)");
    }

    @Test
    void failureKeepsOnlyExceptionName() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        new MailSendLog(jdbc).record("a@example.test", "제목", new MailSendException("smtp said a@example.test bounced"));
        verify(jdbc).update(anyString(), eq("a@example.test"), eq("a@example.test"), eq("제목"), eq("FAILED"), eq("MailSendException"));
    }

    @Test
    void recordNeverBreaksSending() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenThrow(new RuntimeException("db down"));
        new MailSendLog(jdbc).record("a@example.test", "제목", null);
    }
}
