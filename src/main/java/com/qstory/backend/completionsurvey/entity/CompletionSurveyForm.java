package com.qstory.backend.completionsurvey.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 체험 후기 설문 문항 한 버전(db/schema/111 completion_survey_form). active인 버전 하나를 화면이 그린다. */
@Entity
@Table(name = "completion_survey_form")
@Getter
@Setter
@NoArgsConstructor
public class CompletionSurveyForm {
    @Id private Integer version;
    @Column(nullable = false) private boolean active;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> content;
    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private Instant createdAt;
}
