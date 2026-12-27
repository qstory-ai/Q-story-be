package com.qstory.backend.identity.service;

import com.qstory.backend.adminmail.SystemMail;
import com.qstory.backend.adminmail.SystemMailTemplates;
import jakarta.mail.internet.MimeMessage;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * 계정 메일(가입 인증 코드, 비밀번호 재설정 링크)을 한 통씩 보낸다. 기사 PDF 메일(ActivityReportMailService)과 같은
 * SMTP 설정(SES)을 쓴다. SMTP_HOST가 비어 있으면 available()이 false다. 받는 주소와 코드·링크는 로그에 남기지 않는다.
 * SES_CONFIGURATION_SET이 있으면 헤더로 붙여 반송·수신 거부가 같은 구성 세트로 집계되게 한다.
 * 제목과 본문은 관리자 화면에서 고친 문구를 쓴다(SystemMailTemplates). 저장한 문구가 없으면 SystemMail의 기본 문구다.
 */
@Component
public class EmailVerificationMailer {

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String host;
    private final String from;
    private final String configurationSet;
    private final SystemMailTemplates templates;
    private final String webBaseUrl;

    public EmailVerificationMailer(ObjectProvider<JavaMailSender> mailSender, SystemMailTemplates templates,
            @Value("${spring.mail.host:}") String host,
            @Value("${REPORT_MAIL_FROM:${spring.mail.username:}}") String from,
            @Value("${SES_CONFIGURATION_SET:}") String configurationSet,
            @Value("${QSTORY_WEB_BASE_URL:https://demo.qstory.ai.kr}") String webBaseUrl) {
        this.mailSender = mailSender;
        this.templates = templates;
        this.host = host == null ? "" : host.trim();
        this.from = from == null ? "" : from.trim();
        this.configurationSet = configurationSet == null ? "" : configurationSet.trim();
        String base = webBaseUrl == null ? "" : webBaseUrl.trim();
        this.webBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    public boolean available() {
        return !host.isEmpty() && mailSender.getIfAvailable() != null;
    }

    /** 보내기에 실패하면 예외를 그대로 던진다 - 호출한 쪽이 사용자에게 다시 시도하라고 알린다. */
    public void send(String to, String code, long validMinutes) throws Exception {
        SystemMail.Text mail = templates.render(SystemMail.EMAIL_VERIFICATION,
                Map.of("코드", code, "분", String.valueOf(validMinutes)));
        sendPlain(to, mail.subject(), mail.body());
    }

    /** 겨울방학 사전신청 비회원 인증 코드(187). 실패하면 예외를 던진다. */
    public void sendWinterPreregCode(String to, String code, long validMinutes) throws Exception {
        SystemMail.Text mail = templates.render(SystemMail.WINTER_PREREG_CODE,
                Map.of("코드", code, "분", String.valueOf(validMinutes)));
        sendPlain(to, mail.subject(), mail.body());
    }

    /**
     * 겨울방학 사전신청 확인 메일(187). 광고가 아닌 신청 내역 안내다. 실패하면 예외를 던진다.
     * {링크}는 QSTORY_WEB_BASE_URL/winter다. 비밀번호 재설정 링크와 같은 주소 설정을 쓴다.
     */
    public void sendWinterPreregConfirmed(String to, boolean purchaseMailOptIn) throws Exception {
        SystemMail.Text mail = templates.render(SystemMail.WINTER_PREREG_CONFIRMED,
                Map.of("이메일", to, "구매안내", purchaseMailOptIn ? "받기로 하셨어요" : "받지 않기로 하셨어요",
                        "링크", winterPreregLink()));
        sendPlain(to, mail.subject(), mail.body());
    }

    String winterPreregLink() {
        return webBaseUrl + "/winter";
    }

    /** 비밀번호 재설정 링크 메일. 실패하면 예외를 던진다. */
    public void sendPasswordReset(String to, String link, long validMinutes) throws Exception {
        SystemMail.Text mail = templates.render(SystemMail.PASSWORD_RESET,
                Map.of("링크", link, "분", String.valueOf(validMinutes)));
        sendPlain(to, mail.subject(), mail.body());
    }

    /** 글자 메일 한 통. 관리자 화면의 자동 메일 시험 보내기도 이것을 쓴다. */
    public void sendPlain(String to, String subject, String text) throws Exception {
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
}
