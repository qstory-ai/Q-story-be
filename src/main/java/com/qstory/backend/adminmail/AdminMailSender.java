package com.qstory.backend.adminmail;

import jakarta.mail.internet.MimeMessage;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * 회원 메일 한 통을 SES SMTP로 보낸다. 인증 메일(EmailVerificationMailer)과 같은 보내는 주소·구성 세트를 쓴다.
 * 글자 본문과 HTML 본문을 함께 넣고, 이미지는 본문 안에 붙인다(cid). 받는 주소는 로그에 남기지 않는다.
 * 한 통마다 누구(계정·사전신청 id)에게 어떤 제목으로 갔는지 MailSendLog에 남긴다.
 */
@Component
public class AdminMailSender {

    public record Image(byte[] bytes, String contentType) {}

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String host;
    private final String from;
    private final String configurationSet;
    /** 보낸 기록. 없으면(단위 테스트) 남기지 않는다. */
    private MailSendLog sendLog;

    public AdminMailSender(ObjectProvider<JavaMailSender> mailSender,
            @Value("${spring.mail.host:}") String host,
            @Value("${REPORT_MAIL_FROM:${spring.mail.username:}}") String from,
            @Value("${SES_CONFIGURATION_SET:}") String configurationSet) {
        this.mailSender = mailSender;
        this.host = host == null ? "" : host.trim();
        this.from = from == null ? "" : from.trim();
        this.configurationSet = configurationSet == null ? "" : configurationSet.trim();
    }

    @Autowired(required = false)
    void setSendLog(MailSendLog sendLog) {
        this.sendLog = sendLog;
    }

    public boolean available() {
        return !host.isEmpty() && mailSender.getIfAvailable() != null;
    }

    public void send(String to, AdminMailRenderer.Rendered mail, Image image) throws Exception {
        send(to, mail, image == null ? Map.of() : Map.of(AdminMailRenderer.IMAGE_CID, image), null);
    }

    /** 이미지 여러 장(cid 이름 → 파일)과 답장 받을 주소를 함께 보낸다. 가입 안내 메일이 쓴다. */
    public void send(String to, AdminMailRenderer.Rendered mail, Map<String, Image> inline, String replyTo) throws Exception {
        try {
            deliver(to, mail, inline, replyTo);
        } catch (Exception e) {
            if (sendLog != null) sendLog.record(to, mail.subject(), e);
            throw e;
        }
        if (sendLog != null) sendLog.record(to, mail.subject(), null);
    }

    private void deliver(String to, AdminMailRenderer.Rendered mail, Map<String, Image> inline, String replyTo) throws Exception {
        JavaMailSender sender = mailSender.getObject();
        MimeMessage message = sender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED, "UTF-8");
        if (!from.isEmpty()) helper.setFrom(from, "큐스토리");
        helper.setTo(to);
        helper.setSubject(mail.subject());
        if (replyTo != null && !replyTo.isBlank()) helper.setReplyTo(replyTo.trim());
        helper.setText(mail.text(), mail.html());
        for (Map.Entry<String, Image> e : inline.entrySet()) {
            helper.addInline(e.getKey(), new ByteArrayResource(e.getValue().bytes()), e.getValue().contentType());
        }
        if (!configurationSet.isEmpty()) message.setHeader("X-SES-CONFIGURATION-SET", configurationSet);
        sender.send(message);
    }
}
