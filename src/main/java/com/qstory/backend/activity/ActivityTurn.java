package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

/** 활동 세션 안의 질문 하나와 아이의 답, 돌아온 말 한 쌍(db/schema/109 activity_turn). */
@Entity @Table(name = "activity_turn")
@Getter @Setter @NoArgsConstructor
public class ActivityTurn {
    @Id private UUID id;
    @Column(nullable = false) private UUID sessionId;
    @Column(nullable = false) private int seq;
    @Column(columnDefinition = "text") private String questionText;
    @Column(length = 80) private String questionSpeakerId;
    @Column(columnDefinition = "text") private String childText;
    @Column(columnDefinition = "text") private String replyText;
    @Column(length = 80) private String replySpeakerId;
    @Column(length = 64) private String route;
    @Column(length = 16) private String inputMode;
    @Column(nullable = false) private boolean redirected;
    private Instant askedAt;
    private Instant answeredAt;
}
