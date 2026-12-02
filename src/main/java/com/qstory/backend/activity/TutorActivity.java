package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity @Table(name = "tutor_story_activity")
@Getter @Setter @NoArgsConstructor
public class TutorActivity {
    @Id private UUID id;
    @Column(nullable = false) private UUID ownerId;
    private UUID lessonId;
    private UUID tutorStudentId;
    @Column(nullable = false) private String storyId;
    @Column(nullable = false) private String activityType;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private Map<String, Object> payload;
    @Column(nullable = false) private Instant createdAt;
}
