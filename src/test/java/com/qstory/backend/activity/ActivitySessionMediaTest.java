package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.realtimeimage.*;
import com.qstory.backend.realtimeimage.entity.RealtimeImage;
import com.qstory.backend.realtimeimage.repository.RealtimeImageRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class ActivitySessionMediaTest {
    final UUID id = UUID.randomUUID(), owner = UUID.randomUUID();
    final ActivitySessionRepository sessions = mock(ActivitySessionRepository.class);
    final RealtimeImageRepository images = mock(RealtimeImageRepository.class);
    final CurrentUserResolver users = mock(CurrentUserResolver.class);
    final TutorStudentRepository students = mock(TutorStudentRepository.class);
    final ActivitySessionController controller = new ActivitySessionController(sessions, mock(ActivityTurnRepository.class),
            mock(ActivityWorkRecordRepository.class), mock(ActivityReportMailRepository.class), mock(ActivityReportMailService.class), students, users, images);

    ActivitySessionMediaTest() {
        ActivitySession session = new ActivitySession();
        session.setId(id); session.setUserId(owner); session.setStoryId("SLEEP"); session.setActivity("AUTHOR");
        when(sessions.findById(id)).thenReturn(Optional.of(session));
    }

    @Test void checksOwnershipBeforeReadingImages() {
        when(users.require()).thenReturn(new CurrentUser(UUID.randomUUID(), Role.TUTOR, null));
        assertThatThrownBy(() -> controller.detail(id)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(images);
    }

    @Test void exposesOnlyThisActivityMediaAndNeverFailedImageUrls() {
        when(users.require()).thenReturn(new CurrentUser(owner, Role.PARENT, null));
        when(images.findBySessionIdAndStoryIdAndKindOrderByCreatedAtAsc(id, "SLEEP", RealtimeImageKind.ACTIVITY))
                .thenReturn(List.of(image("ACTIVITY-AUTHOR-TURN", RealtimeImageStatus.READY),
                        image("ACTIVITY-AUTHOR", RealtimeImageStatus.FAILED), image("ACTIVITY-ROBOT", RealtimeImageStatus.READY)));
        var result = (List<Map<String, Object>>) controller.detail(id).get("images");
        assertThat(result).hasSize(2);
        assertThat(result.get(0).get("imageUrl")).isEqualTo("https://images.test/work.png");
        assertThat(result.get(1).get("imageUrl")).isNull();
    }

    @Test void linkedParentCanReadStudentMediaButOtherParentCannot() {
        UUID parent = UUID.randomUUID(), studentId = UUID.randomUUID();
        when(users.require()).thenReturn(new CurrentUser(parent, Role.PARENT, null));
        sessions.findById(id).orElseThrow().setTutorStudentId(studentId);
        var student = new com.qstory.backend.tutor.entity.TutorStudent(); student.setId(studentId);
        when(students.findByLinkedParentUser_IdAndDeletedAtIsNullOrderByCreatedAtAsc(parent)).thenReturn(List.of(student));
        assertThat(controller.detail(id)).containsKey("images");
        when(students.findByLinkedParentUser_IdAndDeletedAtIsNullOrderByCreatedAtAsc(parent)).thenReturn(List.of());
        clearInvocations(images);
        assertThatThrownBy(() -> controller.detail(id)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(images);
    }

    @Test void retrievesOldExactReportLinksUsingServerResolvedStudents() {
        UUID parent = UUID.randomUUID(), studentId = UUID.randomUUID();
        String ref = "a".repeat(64);
        when(users.require()).thenReturn(new CurrentUser(parent, Role.PARENT, null));
        var student = new com.qstory.backend.tutor.entity.TutorStudent(); student.setId(studentId);
        when(students.findByLinkedParentUser_IdAndDeletedAtIsNullOrderByCreatedAtAsc(parent)).thenReturn(List.of(student));
        var session = sessions.findById(id).orElseThrow(); session.setTutorStudentId(studentId);
        when(sessions.findForReadingReport(parent, List.of(studentId), ref)).thenReturn(List.of(session));
        var rows = (List<Map<String, Object>>) controller.list(null, null, studentId, ref).get("sessions");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("readingSessionRef")).isEqualTo(ref);
        verify(sessions).findForReadingReport(parent, List.of(studentId), ref);
    }

    RealtimeImage image(String anchor, RealtimeImageStatus status) {
        return RealtimeImage.builder().id(UUID.randomUUID()).sessionId(id).storyId("SLEEP").anchorId(anchor)
                .kind(RealtimeImageKind.ACTIVITY).status(status).createdAt(Instant.now()).imageUrl("https://images.test/work.png").build();
    }
}
