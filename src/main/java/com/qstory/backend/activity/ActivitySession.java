package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

/** 독서 후 활동 한 번(db/schema/109 activity_session). id는 화면이 만든 sessionId다. */
@Entity @Table(name = "activity_session")
@Getter @Setter @NoArgsConstructor
public class ActivitySession {
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String FINISHED = "FINISHED";

    @Id private UUID id;
    @Column(nullable = false) private String storyId;
    @Column(nullable = false, length = 32) private String activity;
    private UUID userId;
    @Column(length = 32) private String userRole;
    private UUID childId;
    private UUID tutorStudentId;
    private UUID lessonId;
    @Column(columnDefinition = "text") private String pendingPrompt;
    @Column(columnDefinition = "text") private String thought;
    @Column(nullable = false, length = 16) private String status;
    @Column(nullable = false) private Instant startedAt;
    private Instant finishedAt;
}
