package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

/**
 * 기사 한 편을 보호자에게 메일로 보낸 기록(db/schema/109 activity_report_mail). work_id가 유일해 한 번만 보낸다.
 * BOUNCED와 COMPLAINED는 보낸 뒤 SES가 SNS로 알려 준 결과다(db/schema/153, SesEventService).
 */
@Entity @Table(name = "activity_report_mail")
@Getter @Setter @NoArgsConstructor
public class ActivityReportMail {
    public enum Status { PENDING, SENT, FAILED, SKIPPED, BOUNCED, COMPLAINED }

    @Id private UUID id;
    @Column(nullable = false, unique = true) private UUID workId;
    @Column(nullable = false) private UUID sessionId;
    private UUID recipientUserId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private Status status;
    @Column(length = 120) private String reason;
    @Column(nullable = false) private Instant createdAt;
    private Instant sentAt;
}
