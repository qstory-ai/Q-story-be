package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import lombok.*;

/**
 * 독후활동 리포트 알림 메일을 보호자에게 보낸 기록(db/schema/109 activity_report_mail).
 * report_key(db/schema/206)가 유일해서 같은 체험(독서 회차, 없으면 활동 세션)에는 한 통만 보낸다. work_id는 그 메일을 부른 작품이다.
 * BOUNCED와 COMPLAINED는 보낸 뒤 SES가 SNS로 알려 준 결과다(db/schema/153, SesEventService).
 */
@Entity @Table(name = "activity_report_mail")
@Getter @Setter @NoArgsConstructor
public class ActivityReportMail {
    public enum Status { PENDING, SENT, FAILED, SKIPPED, BOUNCED, COMPLAINED }

    @Id private UUID id;
    @Column(nullable = false, unique = true) private UUID workId;
    @Column(nullable = false) private UUID sessionId;
    @Column(length = 100, unique = true) private String reportKey;
    private UUID recipientUserId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private Status status;
    @Column(length = 120) private String reason;
    @Column(nullable = false) private Instant createdAt;
    private Instant sentAt;
}
