package com.qstory.backend.winterprereg;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 겨울방학 사전신청 한 건(187). 이메일은 소문자로 저장한다. 비회원 신청은 user_id가 비어 있다가
 * 같은 이메일로 로그인하면 채워진다. 취소하면 canceled_at만 채우고 행은 남긴다.
 */
@Entity
@Table(name = "winter_prereg")
@Getter
@Setter
@NoArgsConstructor
public class WinterPrereg {

    @Id
    private UUID id;

    @Column(name = "event_code", nullable = false, columnDefinition = "text")
    private String eventCode;

    @Column(nullable = false, length = 320)
    private String email;

    @Column(name = "user_id")
    private UUID userId;

    /** BASIC, PREMIUM, UNDECIDED 또는 null(고르지 않음). */
    @Column(columnDefinition = "text")
    private String product;

    @Column(name = "privacy_agreed_at", nullable = false)
    private Instant privacyAgreedAt;

    @Column(name = "purchase_mail_opt_in", nullable = false)
    private boolean purchaseMailOptIn;

    @Column(name = "purchase_mail_opt_in_at")
    private Instant purchaseMailOptInAt;

    @Column(name = "entry_from", columnDefinition = "text")
    private String entryFrom;

    @Column(name = "utm_source", columnDefinition = "text")
    private String utmSource;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "canceled_at")
    private Instant canceledAt;

    /** 신청 확인 메일을 보낸 시각. 보내지 못했으면 비어 있다. */
    @Column(name = "confirmation_sent_at")
    private Instant confirmationSentAt;
}
