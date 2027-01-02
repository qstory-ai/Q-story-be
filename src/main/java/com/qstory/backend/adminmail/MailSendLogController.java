package com.qstory.backend.adminmail;

import com.qstory.backend.identity.service.QaAccessService;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 화면 회원 메일 > 보낸 메일 기록. 관리자만 본다.
 * q에 이메일이나 아이디를 넣으면 그 사람에게 간 메일만 보여 준다.
 * 찾는 이메일이 접속 기록(주소)에 남지 않도록 본문으로 받는다.
 */
@RestController
public class MailSendLogController {

    public record Query(String q) {}

    private final QaAccessService access;
    private final MailSendLog sendLog;

    public MailSendLogController(QaAccessService access, MailSendLog sendLog) {
        this.access = access;
        this.sendLog = sendLog;
    }

    @PostMapping("/v1/admin/mail/send-log")
    public List<MailSendLog.Entry> recent(@RequestBody(required = false) Query body) {
        access.requireManager();
        return sendLog.recent(body == null ? null : body.q());
    }
}
