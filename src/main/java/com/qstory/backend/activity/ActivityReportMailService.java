package com.qstory.backend.activity;

import com.qstory.backend.adminmail.SystemMail;
import com.qstory.backend.adminmail.SystemMailTemplates;

import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 꼬마 기자단 기사(activity_work)를 PDF로 만들어 보호자에게 메일로 보낸다. 활동을 마칠 때(ActivitySessionController.finish) 한 번 부른다.
 *
 * <p>받는 사람은 서버가 정한다. 화면이 보낸 값은 쓰지 않는다.
 * <ul>
 *   <li>부모 계정으로 한 활동: 그 부모 계정의 이메일</li>
 *   <li>선생님이 학생(tutor_student)으로 한 활동: 그 학생이 그 선생님 학생일 때만, 연결된 보호자(linked_parent_user)의 이메일</li>
 *   <li>그 밖(익명 체험, 연결된 보호자 없음, 이메일 없음): 보내지 않고 SKIPPED와 이유만 남긴다</li>
 * </ul>
 *
 * <p>같은 기사는 한 번만 보낸다. activity_report_mail.work_id가 유일해서 두 번째 insert가 막힌다. 발송은 전용 풀에서 해서
 * 활동 마치기 요청이 SMTP를 기다리지 않는다. SMTP_HOST가 비어 있으면 보내지 않고 SKIPPED(mail-disabled)로 남긴다.
 * 받는 주소는 DB와 로그 어디에도 남기지 않는다.
 */
@Service
public class ActivityReportMailService {
    private static final Logger log = LoggerFactory.getLogger(ActivityReportMailService.class);
    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneId.of("Asia/Seoul"));

    private final ActivityWorkRecordRepository works;
    private final ActivityReportMailRepository mails;
    private final AppUserRepository users;
    private final ChildRepository children;
    private final TutorStudentRepository students;
    private final ActivityReportPdf pdf;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final Executor executor;
    private final TransactionTemplate transaction;
    private final String host;
    private final String from;
    /** SES 구성 세트 이름. 비어 있으면 헤더를 붙이지 않는다. 이벤트(반송·수신 거부)를 SNS로 받으려면 필요하다. */
    private String configurationSet = "";

    private SystemMailTemplates templates;

    public ActivityReportMailService(ActivityWorkRecordRepository works, ActivityReportMailRepository mails,
            AppUserRepository users, ChildRepository children, TutorStudentRepository students, ActivityReportPdf pdf,
            ObjectProvider<JavaMailSender> mailSender, @Qualifier("reportMailExecutor") Executor executor,
            PlatformTransactionManager transactionManager,
            @Value("${spring.mail.host:}") String host,
            @Value("${REPORT_MAIL_FROM:${spring.mail.username:}}") String from) {
        this.works = works; this.mails = mails; this.users = users; this.children = children; this.students = students;
        this.pdf = pdf; this.mailSender = mailSender; this.executor = executor;
        this.transaction = new TransactionTemplate(transactionManager);
        this.host = host == null ? "" : host.trim();
        this.from = from == null ? "" : from.trim();
    }

    /** 메일 문구. 테스트처럼 없으면 기본 문구를 쓴다. */
    @Autowired(required = false)
    void setTemplates(SystemMailTemplates templates) {
        this.templates = templates;
    }

    @Value("${SES_CONFIGURATION_SET:}")
    void setConfigurationSet(String configurationSet) {
        this.configurationSet = configurationSet == null ? "" : configurationSet.trim();
    }

    /** 받는 사람. skipReason이 있으면 보내지 않는다. email은 메모리에서만 쓴다. */
    record Recipient(UUID userId, String email, String reporterName, String skipReason) {
        static Recipient skip(UUID userId, String reporterName, String reason) { return new Recipient(userId, null, reporterName, reason); }
    }

    /**
     * 이 세션의 마지막 기사를 보낼 차례로 올린다. 이미 보낸(또는 올린) 기사면 그 상태를 그대로 돌려준다.
     * 익명 활동이거나 기사가 없으면 null.
     */
    public ActivityReportMail.Status queue(UUID sessionId, UUID callerId) {
        if (callerId == null) return null;
        ActivityWorkRecord work = works.findTopBySessionIdAndActivityOrderByCreatedAtDesc(sessionId, "REPORTER").orElse(null);
        if (work == null || !Objects.equals(work.getUserId(), callerId)) return null;
        var existing = mails.findByWorkId(work.getId());
        if (existing.isPresent()) return existing.get().getStatus();
        ActivityReportMail mail = new ActivityReportMail();
        mail.setId(UUID.randomUUID());
        mail.setWorkId(work.getId());
        mail.setSessionId(sessionId);
        mail.setStatus(ActivityReportMail.Status.PENDING);
        mail.setCreatedAt(Instant.now());
        try {
            mails.saveAndFlush(mail);
        } catch (DataIntegrityViolationException alreadyQueued) {
            // 활동 마치기를 거의 동시에 두 번 눌렀을 때. 먼저 들어간 행이 보낸다.
            return mails.findByWorkId(work.getId()).map(ActivityReportMail::getStatus).orElse(ActivityReportMail.Status.PENDING);
        }
        try {
            executor.execute(() -> deliver(mail.getId()));
        } catch (RejectedExecutionException full) {
            finish(mail.getId(), null, ActivityReportMail.Status.FAILED, "queue-full");
            return ActivityReportMail.Status.FAILED;
        }
        return ActivityReportMail.Status.PENDING;
    }

    /** 실제 발송. 전용 풀에서 돈다. 테스트는 같은 스레드 실행기로 바로 부른다. */
    void deliver(UUID mailId) {
        ActivityReportMail mail = mails.findById(mailId).orElse(null);
        if (mail == null) return;
        ActivityWorkRecord work = works.findById(mail.getWorkId()).orElse(null);
        if (work == null) {
            finish(mailId, null, ActivityReportMail.Status.SKIPPED, "work-deleted");
            return;
        }
        Recipient to;
        try {
            to = transaction.execute(status -> recipient(work));
        } catch (Exception error) {
            log.warn("activity-report-mail.failed step=recipient reason={}", error.toString());
            finish(mailId, null, ActivityReportMail.Status.FAILED, "recipient-error");
            return;
        }
        if (to.skipReason() != null) {
            finish(mailId, to.userId(), ActivityReportMail.Status.SKIPPED, to.skipReason());
            log.info("activity-report-mail.skipped reason={}", to.skipReason());
            return;
        }
        JavaMailSender sender = host.isEmpty() ? null : mailSender.getIfAvailable();
        if (sender == null) {
            finish(mailId, to.userId(), ActivityReportMail.Status.SKIPPED, "mail-disabled");
            log.info("activity-report-mail.skipped reason=mail-disabled");
            return;
        }
        try {
            byte[] file = pdf.render(work, to.reporterName());
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            if (!from.isEmpty()) helper.setFrom(from, "큐스토리");
            helper.setTo(to.email());
            SystemMail.Text text = text(to.reporterName(), work.getTitle());
            helper.setSubject(text.subject());
            helper.setText(text.body(), false);
            // SES SMTP가 읽는 헤더. 구성 세트로 이벤트를 SNS에 보내고, 태그로 어느 행의 메일인지 되찾는다(SesEventService).
            if (!configurationSet.isEmpty()) message.setHeader("X-SES-CONFIGURATION-SET", configurationSet);
            message.setHeader("X-SES-MESSAGE-TAGS", SesEventService.MAIL_TAG + "=" + mailId);
            helper.addAttachment("qstory-article-" + FILE_DATE.format(work.getCreatedAt()) + ".pdf",
                    new ByteArrayResource(file), "application/pdf");
            sender.send(message);
            finish(mailId, to.userId(), ActivityReportMail.Status.SENT, null);
            log.info("activity-report-mail.sent bytes={}", file.length);
        } catch (Exception error) {
            log.warn("activity-report-mail.failed step=send reason={}", error.toString());
            finish(mailId, to.userId(), ActivityReportMail.Status.FAILED, reason(error));
        }
    }

    /** 트랜잭션 안에서 부른다(연결된 보호자는 지연 로딩이다). */
    Recipient recipient(ActivityWorkRecord work) {
        if (work.getUserId() == null) return Recipient.skip(null, null, "anonymous");
        if ("PARENT".equals(work.getUserRole())) {
            String name = work.getChildId() == null ? null : children.findByIdAndParent_Id(work.getChildId(), work.getUserId())
                    .map(child -> child.getName()).orElse(null);
            AppUser parent = users.findByIdAndDeletedAtIsNull(work.getUserId()).orElse(null);
            return to(parent, name);
        }
        if (work.getTutorStudentId() != null) {
            TutorStudent student = students.findById(work.getTutorStudentId()).orElse(null);
            // 학생 id는 요청 값이라, 그 학생이 기사를 만든 선생님의 학생일 때만 보호자에게 보낸다.
            if (student == null || student.getDeletedAt() != null || student.getTutor() == null
                    || !Objects.equals(student.getTutor().getId(), work.getUserId()))
                return Recipient.skip(null, null, "student-not-owned");
            AppUser parent = student.getLinkedParentUser();
            if (parent == null) return Recipient.skip(null, student.getName(), "no-linked-parent");
            return to(parent.getDeletedAt() == null ? parent : null, student.getName());
        }
        return Recipient.skip(null, null, "no-recipient");
    }

    private static Recipient to(AppUser parent, String reporterName) {
        if (parent == null) return Recipient.skip(null, reporterName, "no-parent");
        if (parent.isQaTestAccount()) return Recipient.skip(parent.getId(), reporterName, "qa-test-account");
        String email = parent.getEmail();
        if (email == null || email.isBlank() || !email.contains("@")) return Recipient.skip(parent.getId(), reporterName, "no-email");
        return new Recipient(parent.getId(), email.trim(), reporterName, null);
    }

    /** 관리자 화면에서 고친 문구(없으면 기본 문구)에 기자 이름과 기사 제목을 채운다. */
    SystemMail.Text text(String reporterName, String title) {
        String who = reporterName == null || reporterName.isBlank() ? "우리 아이" : reporterName.trim() + " 기자";
        Map<String, String> values = Map.of("기자", who, "기사제목", title == null ? "" : title);
        return templates == null ? SystemMail.REPORTER_ARTICLE.fill(SystemMail.REPORTER_ARTICLE.defaults(), values)
                : templates.render(SystemMail.REPORTER_ARTICLE, values);
    }

    private void finish(UUID mailId, UUID recipientUserId, ActivityReportMail.Status status, String reason) {
        mails.findById(mailId).ifPresent(mail -> {
            mail.setRecipientUserId(recipientUserId);
            mail.setStatus(status);
            mail.setReason(reason);
            if (status == ActivityReportMail.Status.SENT) mail.setSentAt(Instant.now());
            mails.save(mail);
        });
    }

    private static String reason(Exception error) {
        String value = error.getClass().getSimpleName();
        return value.length() > 120 ? value.substring(0, 120) : value;
    }
}
