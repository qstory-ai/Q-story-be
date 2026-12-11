package com.qstory.backend.identity.service;

import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * 계정 메일(가입 인증 코드, 비밀번호 재설정 링크)을 한 통씩 보낸다. 기사 PDF 메일(ActivityReportMailService)과 같은
 * SMTP 설정(SES)을 쓴다. SMTP_HOST가 비어 있으면 available()이 false다. 받는 주소와 코드·링크는 로그에 남기지 않는다.
 * SES_CONFIGURATION_SET이 있으면 헤더로 붙여 반송·수신 거부가 같은 구성 세트로 집계되게 한다.
 */
@Component
public class EmailVerificationMailer {

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String host;
    private final String from;
    private final String configurationSet;

    public EmailVerificationMailer(ObjectProvider<JavaMailSender> mailSender,
            @Value("${spring.mail.host:}") String host,
            @Value("${REPORT_MAIL_FROM:${spring.mail.username:}}") String from,
            @Value("${SES_CONFIGURATION_SET:}") String configurationSet) {
        this.mailSender = mailSender;
        this.host = host == null ? "" : host.trim();
        this.from = from == null ? "" : from.trim();
        this.configurationSet = configurationSet == null ? "" : configurationSet.trim();
    }

    public boolean available() {
        return !host.isEmpty() && mailSender.getIfAvailable() != null;
    }

    /** 보내기에 실패하면 예외를 그대로 던진다 - 호출한 쪽이 사용자에게 다시 시도하라고 알린다. */
    public void send(String to, String code, long validMinutes) throws Exception {
        deliver(to, "[큐스토리] 이메일 인증 코드 " + code, body(code, validMinutes));
    }

    /** 비밀번호 재설정 링크 메일. 실패하면 예외를 던진다. */
    public void sendPasswordReset(String to, String link, long validMinutes) throws Exception {
        deliver(to, "[큐스토리] 비밀번호 재설정 안내", passwordResetBody(link, validMinutes));
    }

    private void deliver(String to, String subject, String text) throws Exception {
        JavaMailSender sender = mailSender.getObject();
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
        if (!from.isEmpty()) helper.setFrom(from, "큐스토리");
        helper.setTo(to);
        helper.setSubject(subject);
        helper.setText(text, false);
        if (!configurationSet.isEmpty()) message.setHeader("X-SES-CONFIGURATION-SET", configurationSet);
        sender.send(message);
    }

    static String passwordResetBody(String link, long validMinutes) {
        return "안녕하세요. 큐스토리입니다.\n\n"
                + "비밀번호 재설정을 요청하셨어요. 아래 링크를 눌러 새 비밀번호를 정해 주세요.\n\n"
                + link + "\n\n"
                + "링크는 " + validMinutes + "분 동안 한 번만 쓸 수 있어요.\n"
                + "직접 요청하지 않으셨다면 이 메일은 지우셔도 됩니다. 비밀번호는 바뀌지 않아요.\n";
    }

    static String body(String code, long validMinutes) {
        return "안녕하세요. 큐스토리입니다.\n\n"
                + "가입 화면에 아래 인증 코드를 입력해 주세요.\n\n"
                + "인증 코드: " + code + "\n\n"
                + "코드는 " + validMinutes + "분 동안 쓸 수 있어요.\n"
                + "직접 요청하지 않으셨다면 이 메일은 지우셔도 됩니다.\n";
    }
}
