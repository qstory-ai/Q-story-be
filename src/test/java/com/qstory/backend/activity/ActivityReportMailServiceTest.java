package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.common.util.ReadingSessionRef;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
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

/** 받는 사람을 서버가 정하는지, 같은 체험에 한 통만 보내는지, 리포트 주소를 넣는지, 메일 서버가 없으면 건너뛰는지. */
class ActivityReportMailServiceTest {
    private final UUID parentId = UUID.randomUUID();
    private final UUID tutorId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final Map<UUID, ActivityReportMail> mailRows = new HashMap<>();
    private ActivityWorkRecordRepository works;
    private AppUserRepository users;
    private TutorStudentRepository students;
    private StoryCompletionRepository completions;
    private JavaMailSender sender;
    private ActivityWorkRecord work;

    @BeforeEach
    void setUp() {
        works = mock(ActivityWorkRecordRepository.class);
        users = mock(AppUserRepository.class);
        students = mock(TutorStudentRepository.class);
        completions = mock(StoryCompletionRepository.class);
        sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
        work = work(sessionId, "REPORTER", "과자집에서 만난 그레텔", null);
        stub(work);
    }

    private ActivityWorkRecord work(UUID session, String activity, String title, String readingRef) {
        ActivityWorkRecord value = new ActivityWorkRecord();
        value.setId(UUID.randomUUID());
        value.setCreatedAt(Instant.parse("2026-12-01T03:00:00Z"));
        value.setSessionId(session);
        value.setStoryId("hansel-gretel");
        value.setActivity(activity);
        value.setTitle(title);
        value.setBody("본문이에요");
        value.setUserId(parentId);
        value.setUserRole("PARENT");
        value.setLayout(readingRef == null ? Map.of() : Map.of("readingSessionRef", readingRef));
        return value;
    }

    private final Map<UUID, ActivityWorkRecord> workBySession = new HashMap<>();
    private final Map<UUID, ActivityWorkRecord> workById = new HashMap<>();

    private void stub(ActivityWorkRecord value) {
        workBySession.put(value.getSessionId(), value);
        workById.put(value.getId(), value);
        if (workBySession.size() > 1 || workById.size() > 1) return;
        when(works.findTopBySessionIdAndActivityInOrderByCreatedAtDesc(any(), any()))
                .thenAnswer(call -> Optional.ofNullable(workBySession.get(call.<UUID>getArgument(0))));
        when(works.findById(any())).thenAnswer(call -> Optional.ofNullable(workById.get(call.<UUID>getArgument(0))));
    }

    private ActivityReportMailService service(String host) {
        ActivityReportMailRepository mails = mock(ActivityReportMailRepository.class);
        when(mails.findByWorkId(any())).thenAnswer(call -> mailRows.values().stream()
                .filter(mail -> mail.getWorkId().equals(call.getArgument(0))).findFirst());
        when(mails.findByReportKey(any())).thenAnswer(call -> mailRows.values().stream()
                .filter(mail -> call.getArgument(0).equals(mail.getReportKey())).findFirst());
        when(mails.saveAndFlush(any())).thenAnswer(call -> {
            ActivityReportMail m = call.getArgument(0);
            // report_key 유일 제약을 흉내 낸다.
            if (mailRows.values().stream().anyMatch(o -> o.getReportKey().equals(m.getReportKey())))
                throw new org.springframework.dao.DataIntegrityViolationException("report_key");
            mailRows.put(m.getId(), m);
            return m;
        });
        when(mails.findById(any())).thenAnswer(call -> Optional.ofNullable(mailRows.get(call.<UUID>getArgument(0))));
        when(mails.save(any())).thenAnswer(call -> { ActivityReportMail m = call.getArgument(0); mailRows.put(m.getId(), m); return m; });
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(sender);
        return new ActivityReportMailService(works, mails, users, mock(ChildRepository.class), students, completions,
                provider, Runnable::run, mock(PlatformTransactionManager.class), host, "noreply@example.com", "https://web.test/");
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

    private String sentText() throws Exception {
        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        return sent.getValue().getSubject() + "\n" + sent.getValue().getContent();
    }

    @Test
    void sendsReportNoticeToTheParentOnceEvenIfFinishedTwice() throws Exception {
        when(users.findByIdAndDeletedAtIsNull(parentId)).thenReturn(Optional.of(user(parentId, "parent@example.com")));
        var service = service("smtp.example.com");

        assertThat(service.queue(sessionId, parentId)).isEqualTo(ActivityReportMail.Status.PENDING);
        assertThat(service.queue(sessionId, parentId)).isEqualTo(ActivityReportMail.Status.SENT);

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        MimeMessage message = sent.getValue();
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("parent@example.com");
        // 첨부 없이 글자 본문 하나다. 독서 회차가 없으니 리포트 목록으로 보낸다.
        assertThat(message.getContent()).isInstanceOf(String.class);
        assertThat(message.getSubject()).isEqualTo("[큐스토리] 우리 아이의 독서 리포트가 도착했어요");
        assertThat((String) message.getContent()).contains("꼬마 기자단 활동을 마쳤어요").contains("만든 작품: 과자집에서 만난 그레텔")
                .contains("리포트 보기: https://web.test/reports\n");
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
        assertThat(recipient.childName()).isEqualTo("지우");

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

    @Test
    void secondActivityInTheSameReadingDoesNotSendAgain() throws Exception {
        when(users.findByIdAndDeletedAtIsNull(parentId)).thenReturn(Optional.of(user(parentId, "parent@example.com")));
        UUID readingId = UUID.randomUUID();
        String ref = ReadingSessionRef.of(readingId);
        ActivityWorkRecord article = work(sessionId, "REPORTER", "기사", ref);
        stub(article);
        var service = service("smtp.example.com");
        assertThat(service.queue(sessionId, parentId)).isEqualTo(ActivityReportMail.Status.PENDING);

        // 같은 회차에서 로봇도 만들고 마쳤다. 새 행을 만들지 않고 앞 메일 상태를 돌려준다.
        UUID robotSession = UUID.randomUUID();
        ActivityWorkRecord robot = work(robotSession, "ROBOT", "청소 로봇", ref);
        stub(robot);
        assertThat(service.queue(robotSession, parentId)).isEqualTo(ActivityReportMail.Status.SENT);
        verify(sender).send(any(MimeMessage.class));
        assertThat(only().getReportKey()).isEqualTo("reading:" + ref);

        // 다른 회차의 동화작가는 따로 간다.
        UUID authorSession = UUID.randomUUID();
        stub(work(authorSession, "AUTHOR", "눈사람 이야기", ReadingSessionRef.of(UUID.randomUUID())));
        assertThat(service.queue(authorSession, parentId)).isEqualTo(ActivityReportMail.Status.PENDING);
        assertThat(mailRows).hasSize(2);
    }

    @Test
    void linksTheReportOfTheReadingWhenItExists() throws Exception {
        when(users.findByIdAndDeletedAtIsNull(parentId)).thenReturn(Optional.of(user(parentId, "parent@example.com")));
        UUID readingId = UUID.randomUUID();
        UUID completionId = UUID.randomUUID();
        when(completions.findRecentSessionIds(any(), any(), any())).thenReturn(List.of(
                new Object[] {UUID.randomUUID(), UUID.randomUUID()}, new Object[] {completionId, readingId}));
        stub(work(sessionId, "AUTHOR", "눈사람 이야기", ReadingSessionRef.of(readingId)));

        service("smtp.example.com").queue(sessionId, parentId);

        assertThat(sentText()).contains("오늘은 내가 동화작가 활동을 마쳤어요")
                .contains("리포트 보기: https://web.test/reports/" + completionId + "\n");
    }

    @Test
    void ignoresActivitiesWithoutReport() {
        assertThat(service("smtp.example.com").queue(UUID.randomUUID(), parentId)).isNull();
        assertThat(mailRows).isEmpty();
    }
}
