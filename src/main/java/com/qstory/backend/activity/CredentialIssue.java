package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 발급한 자격증 한 장(db/schema/110 credential_issue). rendered는 발급 순간 채운 카드라 템플릿을 고쳐도 바뀌지 않는다. */
@Entity @Table(name = "credential_issue")
@Getter @Setter @NoArgsConstructor
public class CredentialIssue {
    @Id private UUID id;
    @Column(nullable = false) private Instant issuedAt;
    private UUID templateId;
    private Integer templateVersion;
    @Column(nullable = false, length = 32) private String job;
    @Column(nullable = false, length = 16) private String kind;
    @Column(nullable = false) private String storyId;
    private UUID sessionId;
    private UUID workId;
    private UUID userId;
    private UUID childId;
    private UUID tutorStudentId;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private Map<String, Object> rendered;
}
