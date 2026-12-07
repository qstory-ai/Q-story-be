package com.qstory.backend.tutor.entity;

import com.qstory.backend.common.util.ChildAge;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.tutor.TutorLessonType;
import com.qstory.backend.tutor.TutorStudentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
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

/**
 * 선생님(TUTOR)이 등록한 학생 한 명 - ClassGroup이 Organization에 속하듯, 이 엔티티는 TUTOR
 * 역할의 AppUser에 속한다. 등록 시점엔 별명/연령대/수업 메모만 저장되고(부모 계정과 아직 연결되지
 * 않음), TutorInvite를 통해 부모가 수락해야 linkedParentUser가 채워지고 status가 CONFIRMED로
 * 바뀐다 - 그 전까지는 리포트 전달이 활성화되지 않는다(TutorStudentService 참고).
 */
@Entity
@Table(name = "tutor_student")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TutorStudent {

    @Id
    @UuidGenerator
    private UUID id;

    /** 담당 선생님. 담임이 아직 없는 기관 반에 들어온 학생만 null이고, 담임이 배정되면 채워진다. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tutor_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private AppUser tutor;

    @Column(nullable = false)
    private String name;

    /** 저장 시점의 "N세" 라벨. birthYear가 있으면 {@link #currentAgeBand()}가 매번 다시 계산한다. */
    @Column(name = "age_band", nullable = false)
    private String ageBand;

    /** ~년생(051). 예전 행은 null이라 그때는 저장된 ageBand를 그대로 쓴다. */
    @Column(name = "birth_year")
    private Integer birthYear;

    @Column(name = "class_type")
    private String classType;

    @Column(name = "prep_note")
    private String prepNote;

    /** 개인 레슨인지 반 수업인지. CLASS면 classGroup이 채워진다(049). */
    @Enumerated(EnumType.STRING)
    @Column(name = "lesson_type", nullable = false)
    @Builder.Default
    private TutorLessonType lessonType = TutorLessonType.INDIVIDUAL;

    /** lessonType이 CLASS일 때 속한 반. 반이 삭제되면 null로 돌아가고 lessonType은 그대로 남는다. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "class_group_id")
    private ClassGroup classGroup;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private TutorStudentStatus status = TutorStudentStatus.PENDING_PARENT;

    /** 부모가 초대를 수락하기 전까지는 null. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_parent_user_id")
    private AppUser linkedParentUser;

    /**
     * 부모가 초대를 수락할 때 연결(또는 생성)되는 부모 쪽 아이 프로필(parent_child). 이 링크가
     * 있어야 선생님 세션의 완주 기록이 아이 프로필로 이어진다(StoryCompletionService 참고).
     * 아이 프로필이 삭제되면 null로 돌아간다(048 마이그레이션 on delete set null).
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "child_id")
    private Child child;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    /** 학부모가 연결된 시각(058). 연결이 풀리면 null. 기관 이용권 좌석을 이 순서로 채운다. */
    @Column(name = "linked_at")
    private Instant linkedAt;

    /**
     * 체험 모드에서 선생님이 현장에서 이름만 올린 학생의 보호자 연결 코드(104). 아이가 이야기를 마친 태블릿 화면의 QR에만
     * 실린다. 보호자가 이 코드로 가입하면 이 학생에 잇고, 연결 전에 남긴 체험 기록도 보게 한다 - 코드를 가진 사람만 그 화면을
     * 본 보호자라서다. 연결되면 지운다(한 번만 쓴다).
     */
    @Column(name = "parent_claim_code")
    private String parentClaimCode;

    /**
     * 선생님이 미리 올린 학생의 보호자 번호 뒷자리 4자리(139). 반 코드로 들어온 학부모가 명단에서 아이를 고를 때
     * 같은 이름을 구분하는 표시로만 쓴다. 문자 발송용 전체 번호는 trial_guardian_contact에 따로 둔다.
     */
    @Column(name = "guardian_phone_last4", length = 4)
    private String guardianPhoneLast4;

    /**
     * 소프트 삭제(053). 선생님이 지운 학생은 목록·일정·수업에서 사라지지만 행은 남는다 - story_completion이
     * 이 학생을 계속 가리켜야 부모가 선생님 리포트를 잃지 않는다. 모든 조회는 deletedAt is null로 거른다.
     */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /**
     * 졸업한 시각(076). 졸업한 학생은 지금 명단·이용권·인원수에서 빠지고 담임(tutor)도 비지만, 반(classGroup)과
     * 학부모 연결은 남는다 - 학부모는 지난 수업 리포트를 계속 보고, 원장·지난 담임은 지난 반에서 이 학생을 본다.
     */
    @Column(name = "graduated_at")
    private Instant graduatedAt;

    public boolean isGraduated() {
        return graduatedAt != null;
    }

    public String currentAgeBand() {
        return birthYear == null ? ageBand : ChildAge.tutorLabel(birthYear);
    }
}
