package com.qstory.backend.winterorder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 겨울방학 그림책 모험대 1기 주문 한 건(189). 금액·반·이용 기간은 주문할 때 값을 남긴다. */
@Entity
@Table(name = "winter_order")
@Getter
@Setter
@NoArgsConstructor
public class WinterOrder {

    @Id
    private UUID id;

    @Column(name = "order_no", nullable = false, unique = true, columnDefinition = "text")
    private String orderNo;

    @Column(name = "event_code", nullable = false, columnDefinition = "text")
    private String eventCode;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "account_email", length = 320)
    private String accountEmail;

    @Column(nullable = false, columnDefinition = "text")
    private String product;

    @Column(name = "list_price", nullable = false)
    private int listPrice;

    @Column(nullable = false)
    private int discount;

    @Column(nullable = false)
    private int amount;

    @Column(name = "prereg_id")
    private UUID preregId;

    /** 프리미엄 실물책을 만들 아이(194). 이름은 주문할 때 이름을 그대로 남긴다. 기본형이면 null이다. */
    @Column(name = "book_child_id")
    private UUID bookChildId;

    @Column(name = "book_child_name", columnDefinition = "text")
    private String bookChildName;

    /** 프리미엄 실물책 배송지(195). 연락처는 숫자만 남긴다. 기본형과 관리자 부여 주문은 null이다. */
    @Column(name = "ship_name", columnDefinition = "text")
    private String shipName;

    @Column(name = "ship_phone", columnDefinition = "text")
    private String shipPhone;

    @Column(name = "ship_zip", columnDefinition = "text")
    private String shipZip;

    @Column(name = "ship_address", columnDefinition = "text")
    private String shipAddress;

    @Column(name = "ship_address_detail", columnDefinition = "text")
    private String shipAddressDetail;

    /** 배송지 개인정보 수집·이용에 동의한 시각. 배송지를 고칠 때마다 다시 적는다. */
    @Column(name = "ship_agreed_at")
    private Instant shipAgreedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "text")
    private WinterCohort cohort;

    @Column(name = "access_starts_on", nullable = false)
    private LocalDate accessStartsOn;

    @Column(name = "access_ends_on", nullable = false)
    private LocalDate accessEndsOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "text")
    private WinterOrderStatus status;

    @Column(name = "terms_agreed_at", nullable = false)
    private Instant termsAgreedAt;

    @Column(name = "deposit_deadline_at", nullable = false)
    private Instant depositDeadlineAt;

    @Column(name = "depositor_name", columnDefinition = "text")
    private String depositorName;

    @Column(name = "deposited_at_text", columnDefinition = "text")
    private String depositedAtText;

    @Column(name = "deposited_amount_text", columnDefinition = "text")
    private String depositedAmountText;

    @Column(name = "check_requested_at")
    private Instant checkRequestedAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "confirmed_by")
    private UUID confirmedBy;

    @Column(name = "canceled_at")
    private Instant canceledAt;

    @Column(name = "expired_at")
    private Instant expiredAt;

    @Column(name = "refund_requested_at")
    private Instant refundRequestedAt;

    /** 보호자가 환불을 요청할 때 고른 사유(195). SCHEDULE, NOT_INTERESTED, HARD_TO_USE, OTHER 중 하나이거나 null이다. */
    @Column(name = "refund_reason", columnDefinition = "text")
    private String refundReason;

    @Column(name = "refunded_at")
    private Instant refundedAt;

    /** 실물 모험책 제작 단계(202). COLLECTING, EDITING, PROOF, PRINTING, SHIPPING 중 하나이거나 null이다. */
    @Column(name = "book_stage", columnDefinition = "text")
    private String bookStage;

    /** 관리자가 올린 원고 쪽(202). [{label, url}] 모양이다. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "book_proof_pages", columnDefinition = "jsonb")
    private List<Map<String, String>> bookProofPages;

    @Column(name = "book_proof_due_on")
    private LocalDate bookProofDueOn;

    @Column(name = "book_ship_expected_on")
    private LocalDate bookShipExpectedOn;

    @Column(name = "book_proof_confirmed_at")
    private Instant bookProofConfirmedAt;

    @Column(name = "book_proof_note", columnDefinition = "text")
    private String bookProofNote;

    @Column(name = "book_proof_noted_at")
    private Instant bookProofNotedAt;

    @Column(name = "admin_note", columnDefinition = "text")
    private String adminNote;

    /** 구매 화면에 들어온 경로(email, home_banner 등)와 utm. 전단지 QR은 utm_source=flyer다. */
    @Column(name = "entry_from", columnDefinition = "text")
    private String entryFrom;

    @Column(name = "utm_source", columnDefinition = "text")
    private String utmSource;

    @Column(name = "utm_medium", columnDefinition = "text")
    private String utmMedium;

    @Column(name = "utm_campaign", columnDefinition = "text")
    private String utmCampaign;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
