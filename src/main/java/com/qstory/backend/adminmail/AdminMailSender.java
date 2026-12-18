package com.qstory.backend.adminmail;

import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * 회원 메일 한 통을 SES SMTP로 보낸다. 인증 메일(EmailVerificationMailer)과 같은 보내는 주소·구성 세트를 쓴다.
 * 글자 본문과 HTML 본문을 함께 넣고, 이미지는 본문 안에 붙인다(cid). 받는 주소는 로그에 남기지 않는다.
 */
@Component
public class AdminMailSender {

    public record Image(byte[] bytes, String contentType) {}

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String host;
    private final String from;
    private final String configurationSet;

    public AdminMailSender(ObjectProvider<JavaMailSender> mailSender,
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

    public void send(String to, AdminMailRenderer.Rendered mail, Image image) throws Exception {
        JavaMailSender sender = mailSender.getObject();
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, "UTF-8");
        if (!from.isEmpty()) helper.setFrom(from, "큐스토리");
        helper.setTo(to);
        helper.setSubject(mail.subject());
        helper.setText(mail.text(), mail.html());
        if (image != null) helper.addInline(AdminMailRenderer.IMAGE_CID, new ByteArrayResource(image.bytes()), image.contentType());
        if (!configurationSet.isEmpty()) message.setHeader("X-SES-CONFIGURATION-SET", configurationSet);
        sender.send(message);
    }
}
