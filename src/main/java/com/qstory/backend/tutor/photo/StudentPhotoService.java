package com.qstory.backend.tutor.photo;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.image.ProfilePhotoData;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Same ownership boundary as the tutor roster; never a public photo URL. */
@Service
public class StudentPhotoService {
    private final TutorStudentRepository students;
    private final JdbcTemplate jdbc;

    public StudentPhotoService(TutorStudentRepository students, JdbcTemplate jdbc) {
        this.students = students;
        this.jdbc = jdbc;
    }

    public Optional<Map<String, String>> get(CurrentUser caller, UUID studentId) {
        requireOwn(caller, studentId);
        return jdbc.query("select content_type, content from tutor_student_photo where student_id = ?",
                (rs, row) -> Map.of("dataUrl", new ProfilePhotoData(rs.getString(1), rs.getBytes(2)).dataUrl()),
                studentId).stream().findFirst();
    }

    @Transactional
    public Map<String, Object> put(CurrentUser caller, UUID studentId, String dataUrl) {
        requireOwn(caller, studentId);
        var image = ProfilePhotoData.decode(dataUrl);
        Instant now = Instant.now();
        jdbc.update("""
                insert into tutor_student_photo (student_id, content, content_type, updated_at) values (?, ?, ?, ?)
                on conflict (student_id) do update set content = excluded.content,
                    content_type = excluded.content_type, updated_at = excluded.updated_at
                """, studentId, image.bytes(), image.contentType(), Timestamp.from(now));
        return Map.of("photoUpdatedAt", now);
    }

    @Transactional
    public void delete(CurrentUser caller, UUID studentId) {
        requireOwn(caller, studentId);
        jdbc.update("delete from tutor_student_photo where student_id = ?", studentId);
    }

    private void requireOwn(CurrentUser caller, UUID studentId) {
        students.findByIdAndTutor_IdAndDeletedAtIsNull(studentId, caller.userId())
                .filter(student -> !student.isGraduated())
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "학생을 찾을 수 없어요.", 404));
    }
}
