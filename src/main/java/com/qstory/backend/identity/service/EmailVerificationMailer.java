package com.qstory.backend.identity.service;

import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * 인증 코드 메일 한 통을 보낸다. 기사 PDF 메일(ActivityReportMailService)과 같은 SMTP 설정을 쓴다.
 * SMTP_HOST가 비어 있으면 available()이 false다. 받는 주소와 코드는 로그에 남기지 않는다.
 */
@Component
public class EmailVerificationMailer {

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String host;
    private final String from;

    public EmailVerificationMailer(ObjectProvider<JavaMailSender> mailSender,
            @Value("${spring.mail.host:}") String host,
            @Value("${REPORT_MAIL_FROM:${spring.mail.username:}}") String from) {
        this.mailSender = mailSender;
        this.host = host == null ? "" : host.trim();
        this.from = from == null ? "" : from.trim();
    }

    public boolean available() {
        return !host.isEmpty() && mailSender.getIfAvailable() != null;
    }

    /** 보내기에 실패하면 예외를 그대로 던진다 - 호출한 쪽이 사용자에게 다시 시도하라고 알린다. */
    public void send(String to, String code, long validMinutes) throws Exception {
        JavaMailSender sender = mailSender.getObject();
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
        if (!from.isEmpty()) helper.setFrom(from, "큐스토리");
        helper.setTo(to);
        helper.setSubject("[큐스토리] 이메일 인증 코드 " + code);
        helper.setText(body(code, validMinutes), false);
        sender.send(message);
    }

    static String body(String code, long validMinutes) {
        return "안녕하세요. 큐스토리입니다.\n\n"
                + "가입 화면에 아래 인증 코드를 입력해 주세요.\n\n"
                + "인증 코드: " + code + "\n\n"
                + "코드는 " + validMinutes + "분 동안 쓸 수 있어요.\n"
                + "직접 요청하지 않으셨다면 이 메일은 지우셔도 됩니다.\n";
    }
}
