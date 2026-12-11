package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.PlatformTransactionManager;

/** 받는 사람을 서버가 정하는지, 같은 기사를 한 번만 보내는지, 메일 서버가 없으면 건너뛰는지. */
class ActivityReportMailServiceTest {
    private final UUID parentId = UUID.randomUUID();
    private final UUID tutorId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final Map<UUID, ActivityReportMail> mailRows = new HashMap<>();
    private ActivityWorkRecordRepository works;
    private AppUserRepository users;
    private TutorStudentRepository students;
    private JavaMailSender sender;
    private ActivityWorkRecord work;

    @BeforeEach
    void setUp() {
        works = mock(ActivityWorkRecordRepository.class);
        users = mock(AppUserRepository.class);
        students = mock(TutorStudentRepository.class);
        sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
        work = ActivityReportPdfTest.work("본문이에요");
        work.setSessionId(sessionId);
        work.setUserId(parentId);
        work.setUserRole("PARENT");
        when(works.findTopBySessionIdAndActivityOrderByCreatedAtDesc(sessionId, "REPORTER")).thenReturn(Optional.of(work));
        when(works.findById(work.getId())).thenReturn(Optional.of(work));
    }

    private ActivityReportMailService service(String host) {
        ActivityReportMailRepository mails = mock(ActivityReportMailRepository.class);
        when(mails.findByWorkId(any())).thenAnswer(call -> mailRows.values().stream()
                .filter(mail -> mail.getWorkId().equals(call.getArgument(0))).findFirst());
        when(mails.findById(any())).thenAnswer(call -> Optional.ofNullable(mailRows.get(call.<UUID>getArgument(0))));
        when(mails.saveAndFlush(any())).thenAnswer(call -> { ActivityReportMail m = call.getArgument(0); mailRows.put(m.getId(), m); return m; });
        when(mails.save(any())).thenAnswer(call -> { ActivityReportMail m = call.getArgument(0); mailRows.put(m.getId(), m); return m; });
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        return new ActivityReportMailService(works, mails, users, mock(ChildRepository.class), students, new ActivityReportPdf(),
                provider, Runnable::run, mock(PlatformTransactionManager.class), host, "noreply@example.com");
    }

    private AppUser user(UUID id, String email) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setEmail(email);
        return user;
    }

    private ActivityReportMail only() {
        assertThat(mailRows).hasSize(1);
        return mailRows.values().iterator().next();
    }

    @Test
    void sendsPdfToTheParentOnceEvenIfFinishedTwice() throws Exception {
        when(users.findByIdAndDeletedAtIsNull(parentId)).thenReturn(Optional.of(user(parentId, "parent@example.com")));
        var service = service("smtp.example.com");

        assertThat(service.queue(sessionId, parentId)).isEqualTo(ActivityReportMail.Status.PENDING);
        assertThat(service.queue(sessionId, parentId)).isEqualTo(ActivityReportMail.Status.SENT);

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        MimeMessage message = sent.getValue();
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("parent@example.com");
        MimeMultipart parts = (MimeMultipart) message.getContent();
        boolean hasPdf = false;
        for (int i = 0; i < parts.getCount(); i++) hasPdf |= "qstory-article-20261201.pdf".equals(parts.getBodyPart(i).getFileName());
        assertThat(hasPdf).isTrue();
        assertThat(only().getStatus()).isEqualTo(ActivityReportMail.Status.SENT);
        assertThat(only().getRecipientUserId()).isEqualTo(parentId);
        // 구성 세트를 정하지 않았으니 그 헤더는 없고, SES 이벤트에서 행을 되찾을 태그는 붙는다.
        assertThat(message.getHeader("X-SES-CONFIGURATION-SET")).isNull();
        assertThat(message.getHeader("X-SES-MESSAGE-TAGS")[0]).isEqualTo("report_mail_id=" + only().getId());
    }

    @Test
    void addsSesConfigurationSetHeaderWhenConfigured() throws Exception {
        when(users.findByIdAndDeletedAtIsNull(parentId)).thenReturn(Optional.of(user(parentId, "parent@example.com")));
        var service = service("smtp.example.com");
        service.setConfigurationSet("qstory-report-mail");

        service.queue(sessionId, parentId);

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        assertThat(sent.getValue().getHeader("X-SES-CONFIGURATION-SET")[0]).isEqualTo("qstory-report-mail");
    }

    @Test
    void skipsWhenSmtpIsNotConfigured() {
        when(users.findByIdAndDeletedAtIsNull(parentId)).thenReturn(Optional.of(user(parentId, "parent@example.com")));
        service("").queue(sessionId, parentId);
        verify(sender, never()).send(any(MimeMessage.class));
        assertThat(only().getStatus()).isEqualTo(ActivityReportMail.Status.SKIPPED);
        assertThat(only().getReason()).isEqualTo("mail-disabled");
    }

    @Test
    void doesNothingForAnotherUsersWorkOrAnonymous() {
        var service = service("smtp.example.com");
        assertThat(service.queue(sessionId, UUID.randomUUID())).isNull();
        assertThat(service.queue(sessionId, null)).isNull();
        assertThat(mailRows).isEmpty();
    }

    @Test
    void tutorActivityGoesToTheLinkedParentOfTheirOwnStudent() {
        UUID studentId = UUID.randomUUID();
        TutorStudent student = new TutorStudent();
        student.setId(studentId);
        student.setName("지우");
        student.setTutor(user(tutorId, "tutor@example.com"));
        student.setLinkedParentUser(user(parentId, "linked@example.com"));
        when(students.findById(studentId)).thenReturn(Optional.of(student));
        work.setUserId(tutorId);
        work.setUserRole("TUTOR");
        work.setTutorStudentId(studentId);

        var recipient = service("smtp.example.com").recipient(work);
        assertThat(recipient.email()).isEqualTo("linked@example.com");
        assertThat(recipient.reporterName()).isEqualTo("지우");

        student.setTutor(user(UUID.randomUUID(), "other@example.com"));
        assertThat(service("smtp.example.com").recipient(work).skipReason()).isEqualTo("student-not-owned");

        student.setTutor(user(tutorId, "tutor@example.com"));
        student.setLinkedParentUser(null);
        assertThat(service("smtp.example.com").recipient(work).skipReason()).isEqualTo("no-linked-parent");
    }

    @Test
    void skipsParentsWithoutEmail() {
        when(users.findByIdAndDeletedAtIsNull(parentId)).thenReturn(Optional.of(user(parentId, null)));
        service("smtp.example.com").queue(sessionId, parentId);
        assertThat(only().getStatus()).isEqualTo(ActivityReportMail.Status.SKIPPED);
        assertThat(only().getReason()).isEqualTo("no-email");
    }
}
