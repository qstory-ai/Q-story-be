package com.qstory.backend.org.guardiancontact;

import com.qstory.backend.tutor.entity.TutorStudent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.annotations.UuidGenerator;

/** 체험 모드에서 현장에 올린 학생의 보호자 문자 연락처(113). 운영진이 체험 뒤 문자를 손으로 보낸다. */
@Entity
@Table(name = "trial_guardian_contact")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TrialGuardianContact {

    @Id
    @UuidGenerator
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tutor_student_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private TutorStudent student;

    /** 숫자만, 01로 시작하는 10~11자리. */
    @Column(nullable = false, length = 11)
    private String phone;

    /** 선생님이 보호자에게 문자 수신과 번호 수집 동의를 받았다고 확인한 시각. */
    @Column(name = "consented_at", nullable = false)
    private Instant consentedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** 운영진이 문자를 보냈다고 표시한 시각. 아직이면 null. */
    @Column(name = "sent_at")
    private Instant sentAt;
}
