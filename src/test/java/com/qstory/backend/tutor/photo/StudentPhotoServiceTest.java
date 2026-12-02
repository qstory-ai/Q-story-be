package com.qstory.backend.tutor.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class StudentPhotoServiceTest {
    private final TutorStudentRepository students = mock(TutorStudentRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final StudentPhotoService service = new StudentPhotoService(students, jdbc);
    private final CurrentUser tutor = new CurrentUser(UUID.randomUUID(), Role.TUTOR, null);
    private final UUID studentId = UUID.randomUUID();
    private final byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 1, 2, 3};

    private String photo() {
        return "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpeg);
    }

    private void ownStudent() {
        when(students.findByIdAndTutor_IdAndDeletedAtIsNull(studentId, tutor.userId()))
                .thenReturn(Optional.of(TutorStudent.builder().id(studentId).build()));
    }

    @Test void savesAndReplacesTheSelectedStudentsPhoto() {
        ownStudent();
        assertThat(service.put(tutor, studentId, photo())).containsKey("photoUpdatedAt");
        verify(jdbc).update(contains("on conflict (student_id) do update"), eq(studentId), eq(jpeg), eq("image/jpeg"), any(Timestamp.class));
    }

    @Test void anotherTutorsOrDeletedStudentCannotBeReadWrittenOrDeleted() {
        assertThatThrownBy(() -> service.get(tutor, studentId)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.put(tutor, studentId, photo())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.delete(tutor, studentId)).isInstanceOf(ApiException.class);
        verifyNoInteractions(jdbc);
    }

    @Test void graduatedStudentCannotBeWritten() {
        when(students.findByIdAndTutor_IdAndDeletedAtIsNull(studentId, tutor.userId()))
                .thenReturn(Optional.of(TutorStudent.builder().id(studentId).graduatedAt(Instant.now()).build()));
        assertThatThrownBy(() -> service.put(tutor, studentId, photo())).isInstanceOf(ApiException.class);
        verifyNoInteractions(jdbc);
    }

    @Test void invalidPhotoNeverReplacesExistingPhoto() {
        ownStudent();
        assertThatThrownBy(() -> service.put(tutor, studentId, "data:image/png;base64,ZmFrZQ==")).isInstanceOf(ApiException.class);
        verifyNoInteractions(jdbc);
    }

    @Test void missingPhotoIsEmptyAndDeleteIsScoped() {
        ownStudent();
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Map<String, String>>>any(), eq(studentId)))
                .thenReturn(List.of());
        assertThat(service.get(tutor, studentId)).isEmpty();
        service.delete(tutor, studentId);
        verify(jdbc).update("delete from tutor_student_photo where student_id = ?", studentId);
    }
}
