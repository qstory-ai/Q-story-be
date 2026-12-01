package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 직업별 자격증 템플릿(db/schema/110 credential_template). storyId가 null이면 모든 이야기의 기본 템플릿이다. */
@Entity @Table(name = "credential_template")
@Getter @Setter @NoArgsConstructor
public class CredentialTemplate {
    @Id private UUID id;
    @Column(nullable = false, length = 32) private String job;
    @Column(nullable = false, length = 16) private String kind;
    private String storyId;
    @Column(nullable = false) private int version;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private Map<String, Object> content;
    @Column(nullable = false) private boolean active;
    @Column(nullable = false) private Instant updatedAt;
}
