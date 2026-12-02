package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** AI가 만든 활동 결과를 만든 그대로 남긴 행(db/schema/107 activity_work). 고치지 않고 새로 만들 때마다 한 행씩 쌓인다. */
@Entity @Table(name = "activity_work")
@Getter @Setter @NoArgsConstructor
public class ActivityWorkRecord {
    @Id private UUID id;
    @Column(nullable = false) private Instant createdAt;
    @Column(nullable = false) private UUID sessionId;
    @Column(nullable = false) private String storyId;
    @Column(nullable = false, length = 32) private String activity;
    private UUID userId;
    @Column(length = 32) private String userRole;
    private UUID childId;
    private UUID tutorStudentId;
    private UUID lessonId;
    @Column(nullable = false, columnDefinition = "text") private String title;
    @Column(nullable = false, columnDefinition = "text") private String body;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private Map<String, Object> layout;
    private String modelId;
    private String promptVersion;
}
