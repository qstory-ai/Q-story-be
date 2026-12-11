package com.qstory.backend.completionsurvey.entity;

import com.qstory.backend.betaevents.TrafficType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/**
 * 완주 후 부모가 남기는 "1분 체험 후기" 한 건 - LaunchNotificationRequest와 마찬가지로 로그인
 * 계정과 무관한 익명 제출이다(무료 데모는 로그인이 없다). 원본 음성이나 전체 리포트 텍스트는
 * 포함하지 않는다.
 */
@Entity
@Table(name = "completion_surveys")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CompletionSurvey {

    @Id
    @UuidGenerator
    private UUID id;

    @Column(name = "story_id", nullable = false, length = 64)
    private String storyId;

    @Column(name = "child_age_band", nullable = false, length = 20)
    private String childAgeBand;

    /** 아래 다섯 칸(몰입·이해·도움·반응·불편)은 보호자만 둘러본(GUARDIAN_ONLY) 후기에서 null일 수 있다(db/schema/153). */
    @Column(name = "child_engagement")
    private Integer childEngagement;

    @Column(name = "input_understanding", length = 100)
    private String inputUnderstanding;

    @Column(name = "help_needed", length = 100)
    private String helpNeeded;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "child_reactions", columnDefinition = "jsonb")
    private List<String> childReactions;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private List<String> disruptions;

    @Column(name = "report_helpfulness", nullable = false)
    private int reportHelpfulness;

    @Column(name = "best_aspect", nullable = false, length = 200)
    private String bestAspect;

    @Column(name = "top_priority", length = 500)
    private String topPriority;

    @Column(name = "retry_interest", nullable = false, length = 100)
    private String retryInterest;

    @Column(name = "one_line_review", length = 500)
    private String oneLineReview;

    @Column(name = "review_usage_consent", nullable = false, length = 100)
    private String reviewUsageConsent;

    @Column(name = "wants_next_stories", length = 100)
    private String wantsNextStories;

    @Column(length = 254)
    private String contact;

    @Column(name = "contact_consent", length = 100)
    private String contactConsent;

    @Column(name = "interview_participation", length = 10)
    private String interviewParticipation;

    @Column(name = "interview_phone", length = 11)
    private String interviewPhone;

    @Column(name = "interview_contact_consent")
    private Boolean interviewContactConsent;

    /** PHONE_INTERVIEW_V1: 인터뷰 일정 안내를 위한 번호 수집·이용 및 연락 동의. */
    @Column(name = "interview_consent_version", length = 32)
    private String interviewConsentVersion;

    /** 답을 받은 문항 버전(completion_survey_form). 예전 앱이 보낸 답은 null이다. */
    @Column(name = "form_version")
    private Integer formVersion;

    /** 오늘 누가 체험했는지(CHILD / GUARDIAN_ONLY). 예전 앱이 보낸 답은 null이다. */
    @Column(name = "experienced_by", length = 20)
    private String experiencedBy;

    /** TrafficType 값. QA·DEV 후기는 디스코드 통계와 그라파나에서 테스트로 뺀다. */
    @Column(name = "traffic_type", nullable = false, length = 16)
    @Builder.Default
    private String trafficType = TrafficType.BETA;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
