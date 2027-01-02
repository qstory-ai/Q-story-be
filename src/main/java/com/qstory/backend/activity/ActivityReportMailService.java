package com.qstory.backend.activity;

import com.qstory.backend.adminmail.MailSendLog;
import com.qstory.backend.adminmail.SystemMail;
import com.qstory.backend.adminmail.SystemMailTemplates;
import com.qstory.backend.common.util.ReadingSessionRef;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.story.service.StoryContentAssemblyService;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.util.List;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 독후활동(꼬마 기자단·동화작가·로봇 만들기)을 마치면 보호자에게 "리포트가 도착했어요" 메일을 보낸다.
 * 활동을 마칠 때(ActivitySessionController.finish) 한 번 부른다. 메일에는 작품을 붙이지 않고 리포트 주소만 넣는다.
 * 리포트 화면에서 작품까지 함께 보고 PDF로 저장하거나 인쇄할 수 있다.
 *
 * <p>받는 사람은 서버가 정한다. 화면이 보낸 값은 쓰지 않는다.
 * <ul>
 *   <li>부모 계정으로 한 활동: 그 부모 계정의 이메일</li>
 *   <li>선생님이 학생(tutor_student)으로 한 활동: 그 학생이 그 선생님 학생일 때만, 연결된 보호자(linked_parent_user)의 이메일</li>
 *   <li>그 밖(익명 체험, 연결된 보호자 없음, 이메일 없음): 보내지 않고 SKIPPED와 이유만 남긴다</li>
 * </ul>
 *
 * <p>같은 체험에는 한 통만 보낸다. 독서 회차가 있으면 그 회차, 없으면 활동 세션을 키(report_key)로 삼고, 이 칸이 유일해서
 * 두 번째 insert가 막힌다. 한 번 읽고 기자단과 로봇을 둘 다 해도 먼저 마친 쪽에서 한 통만 간다. 발송은 전용 풀에서 해서
 * 활동 마치기 요청이 SMTP를 기다리지 않는다. SMTP_HOST가 비어 있으면 보내지 않고 SKIPPED(mail-disabled)로 남긴다.
 * 받는 주소는 DB와 로그 어디에도 남기지 않는다.
 */
@Service
public class ActivityReportMailService {
    private static final Logger log = LoggerFactory.getLogger(ActivityReportMailService.class);
    /** 리포트 알림을 보내는 독후활동과 메일에 쓰는 이름(리포트 화면 reading-activities.ts와 같은 이름). */
    static final Map<String, String> ACTIVITY_NAMES = Map.of(
            "REPORTER", "꼬마 기자단", "AUTHOR", "오늘은 내가 동화작가", "ROBOT", "나만의 로봇 만들기");
    private static final int COMPLETION_LOOKUP = 30;

    private final ActivityWorkRecordRepository works;
    private final ActivityReportMailRepository mails;
    private final AppUserRepository users;
    private final ChildRepository children;
    private final TutorStudentRepository students;
    private final StoryCompletionRepository completions;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final Executor executor;
    private final TransactionTemplate transaction;
    private final String host;
    private final String from;
    private final String webBaseUrl;
    /** 보낸 기록(누구에게 어떤 제목). 없으면(단위 테스트) 남기지 않는다. */
    private MailSendLog sendLog;

    @Autowired(required = false)
    void setSendLog(MailSendLog sendLog) {
        this.sendLog = sendLog;
    }

    /** SES 구성 세트 이름. 비어 있으면 헤더를 붙이지 않는다. 이벤트(반송·수신 거부)를 SNS로 받으려면 필요하다. */
    private String configurationSet = "";

    private SystemMailTemplates templates;
    private StoryContentAssemblyService contents;

    public ActivityReportMailService(ActivityWorkRecordRepository works, ActivityReportMailRepository mails,
            AppUserRepository users, ChildRepository children, TutorStudentRepository students,
            StoryCompletionRepository completions,
            ObjectProvider<JavaMailSender> mailSender, @Qualifier("reportMailExecutor") Executor executor,
            PlatformTransactionManager transactionManager,
            @Value("${spring.mail.host:}") String host,
            @Value("${REPORT_MAIL_FROM:${spring.mail.username:}}") String from,
            @Value("${QSTORY_WEB_BASE_URL:https://demo.qstory.ai.kr}") String webBaseUrl) {
        this.works = works; this.mails = mails; this.users = users; this.children = children; this.students = students;
        this.completions = completions; this.mailSender = mailSender; this.executor = executor;
        this.transaction = new TransactionTemplate(transactionManager);
        this.host = host == null ? "" : host.trim();
        this.from = from == null ? "" : from.trim();
        String base = webBaseUrl == null || webBaseUrl.isBlank() ? "https://demo.qstory.ai.kr" : webBaseUrl.trim();
        this.webBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /** 메일 문구. 테스트처럼 없으면 기본 문구를 쓴다. */
    @Autowired(required = false)
    void setTemplates(SystemMailTemplates templates) {
        this.templates = templates;
    }

    /** 책 제목. 테스트처럼 없으면 빈 제목으로 둔다. */
    @Autowired(required = false)
    void setContents(StoryContentAssemblyService contents) {
        this.contents = contents;
    }

    @Value("${SES_CONFIGURATION_SET:}")
    void setConfigurationSet(String configurationSet) {
        this.configurationSet = configurationSet == null ? "" : configurationSet.trim();
    }

    /** 받는 사람. skipReason이 있으면 보내지 않는다. email은 메모리에서만 쓴다. */
    record Recipient(UUID userId, String email, String childName, String skipReason) {
        static Recipient skip(UUID userId, String childName, String reason) { return new Recipient(userId, null, childName, reason); }
    }

    /** 이 세션의 마지막 독후활동 작품. 없으면 빈 값. ActivitySessionController.finish도 쓴다. */
    java.util.Optional<ActivityWorkRecord> lastWork(UUID sessionId) {
        return works.findTopBySessionIdAndActivityInOrderByCreatedAtDesc(sessionId, ACTIVITY_NAMES.keySet());
    }

    /** 같은 체험을 가리키는 키. 독서 회차가 있으면 회차, 없으면 활동 세션. */
    static String reportKey(ActivityWorkRecord work) {
        String ref = readingRef(work);
        return ref == null ? "session:" + work.getSessionId() : "reading:" + ref;
    }

    private static String readingRef(ActivityWorkRecord work) {
        Object ref = work.getLayout() == null ? null : work.getLayout().get("readingSessionRef");
        return ref instanceof String value && !value.isBlank() ? value : null;
    }

    /**
     * 이 세션의 마지막 독후활동 작품으로 리포트 알림을 보낼 차례에 올린다. 같은 체험에 이미 보낸(또는 올린) 메일이 있으면
     * 그 상태를 그대로 돌려준다. 익명 활동이거나 작품이 없으면 null.
     */
    public ActivityReportMail.Status queue(UUID sessionId, UUID callerId) {
        if (callerId == null) return null;
        ActivityWorkRecord work = lastWork(sessionId).orElse(null);
        if (work == null || !Objects.equals(work.getUserId(), callerId)) return null;
        String key = reportKey(work);
        var existing = mails.findByReportKey(key).or(() -> mails.findByWorkId(work.getId()));
        if (existing.isPresent()) return existing.get().getStatus();
        ActivityReportMail mail = new ActivityReportMail();
        mail.setId(UUID.randomUUID());
        mail.setWorkId(work.getId());
        mail.setSessionId(sessionId);
        mail.setReportKey(key);
        mail.setStatus(ActivityReportMail.Status.PENDING);
        mail.setCreatedAt(Instant.now());
        try {
            mails.saveAndFlush(mail);
        } catch (DataIntegrityViolationException alreadyQueued) {
            // 활동 마치기를 거의 동시에 두 번 눌렀거나, 같은 체험의 다른 활동이 먼저 들어갔을 때. 먼저 들어간 행이 보낸다.
            return mails.findByReportKey(key).map(ActivityReportMail::getStatus).orElse(ActivityReportMail.Status.PENDING);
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
        String link;
        try {
            to = transaction.execute(status -> recipient(work));
            link = reportLink(work);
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
        String subject = null;
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            if (!from.isEmpty()) helper.setFrom(from, "큐스토리");
            helper.setTo(to.email());
            SystemMail.Text text = text(to.childName(), storyTitle(work.getStoryId()), work.getActivity(), work.getTitle(), link);
            subject = text.subject();
            helper.setSubject(subject);
            helper.setText(text.body(), false);
            // SES SMTP가 읽는 헤더. 구성 세트로 이벤트를 SNS에 보내고, 태그로 어느 행의 메일인지 되찾는다(SesEventService).
            if (!configurationSet.isEmpty()) message.setHeader("X-SES-CONFIGURATION-SET", configurationSet);
            message.setHeader("X-SES-MESSAGE-TAGS", SesEventService.MAIL_TAG + "=" + mailId);
            sender.send(message);
            if (sendLog != null) sendLog.record(to.email(), subject, null);
            finish(mailId, to.userId(), ActivityReportMail.Status.SENT, null);
            log.info("activity-report-mail.sent activity={}", work.getActivity());
        } catch (Exception error) {
            log.warn("activity-report-mail.failed step=send reason={}", error.toString());
            if (sendLog != null && subject != null) sendLog.record(to.email(), subject, error);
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

    private static Recipient to(AppUser parent, String childName) {
        if (parent == null) return Recipient.skip(null, childName, "no-parent");
        if (parent.isQaTestAccount()) return Recipient.skip(parent.getId(), childName, "qa-test-account");
        String email = parent.getEmail();
        if (email == null || email.isBlank() || !email.contains("@")) return Recipient.skip(parent.getId(), childName, "no-email");
        return new Recipient(parent.getId(), email.trim(), childName, null);
    }

    /**
     * 리포트 주소. 작품이 가리키는 독서 회차의 기록(story_completion)이 있으면 그 리포트(/reports/{id}),
     * 없으면 리포트 목록(/reports). 두 화면 다 보호자 잠금(ParentPinGate) 뒤에 있다.
     * 선생님 수업 기록도 연결된 보호자가 상세를 볼 수 있다(StoryCompletionService.get).
     */
    String reportLink(ActivityWorkRecord work) {
        String ref = readingRef(work);
        if (ref != null && work.getUserId() != null) {
            List<Object[]> rows = completions.findRecentSessionIds(work.getUserId(), work.getStoryId(), PageRequest.of(0, COMPLETION_LOOKUP));
            for (Object[] row : rows) {
                if (row[1] instanceof UUID session && ref.equals(ReadingSessionRef.of(session))) return webBaseUrl + "/reports/" + row[0];
            }
        }
        return webBaseUrl + "/reports";
    }

    private String storyTitle(String storyId) {
        if (contents == null || storyId == null) return "";
        try {
            var content = contents.get(storyId);
            return content == null ? "" : content.path("packageData").path("story").path("title").asText("");
        } catch (RuntimeException unknown) {
            return "";
        }
    }

    /** 관리자 화면에서 고친 문구(없으면 기본 문구)에 아이 이름, 책, 활동, 작품 제목, 리포트 주소를 채운다. */
    SystemMail.Text text(String childName, String bookTitle, String activity, String workTitle, String link) {
        String who = childName == null || childName.isBlank() ? "우리 아이" : childName.trim() + " 어린이";
        Map<String, String> values = Map.of("아이", who,
                "책", bookTitle == null || bookTitle.isBlank() ? "그림책" : bookTitle.trim(),
                "활동", ACTIVITY_NAMES.getOrDefault(activity, "읽은 후"),
                "작품", workTitle == null ? "" : workTitle,
                "링크", link);
        return templates == null ? SystemMail.ACTIVITY_REPORT.fill(SystemMail.ACTIVITY_REPORT.defaults(), values)
                : templates.render(SystemMail.ACTIVITY_REPORT, values);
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
