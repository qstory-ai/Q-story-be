package com.qstory.backend.activity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 몇 번째 결과인지 셀 때는 부른 사용자가 남긴 행만 센다. 아이 · 학생 id는 요청 값이라 사용자 조건과 함께 쓴다. */
public interface ActivityWorkRecordRepository extends JpaRepository<ActivityWorkRecord, UUID> {
    long countByUserIdAndActivityAndChildId(UUID userId, String activity, UUID childId);
    long countByUserIdAndActivityAndTutorStudentId(UUID userId, String activity, UUID tutorStudentId);
    long countByUserIdAndActivityAndChildIdIsNullAndTutorStudentIdIsNull(UUID userId, String activity);

    List<ActivityWorkRecord> findBySessionIdOrderByCreatedAtAsc(UUID sessionId);
    Optional<ActivityWorkRecord> findTopBySessionIdAndActivityOrderByCreatedAtDesc(UUID sessionId, String activity);

    /** 회원 탈퇴(AccountErasureService). */
    @Modifying
    @Query("delete from ActivityWorkRecord w where w.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
