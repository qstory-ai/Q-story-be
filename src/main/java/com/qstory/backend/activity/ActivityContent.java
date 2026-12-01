package com.qstory.backend.activity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 독서 후 활동 문구 한 묶음(db/schema/108 activity_content). storyId가 null이면 모든 이야기의 기본 문구다. */
@Entity @Table(name = "activity_content")
@Getter @Setter @NoArgsConstructor
public class ActivityContent {
    @Id private UUID id;
    @Column(nullable = false, length = 32) private String activity;
    private String storyId;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private Map<String, Object> content;
    @Column(nullable = false) private Instant updatedAt;
}
