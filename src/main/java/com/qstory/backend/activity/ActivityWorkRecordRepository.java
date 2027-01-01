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
    /** 몇 번째 활동인지 셀 때 쓴다. 지금 세션을 뺀 다른 세션 수다. 한 세션에서 다시 만든 작품은 한 번으로 친다. */
    @Query("select count(distinct w.sessionId) from ActivityWorkRecord w where w.userId = :userId and w.activity = :activity"
            + " and w.childId = :childId and w.sessionId <> :sessionId")
    long countOtherSessionsOfChild(@Param("userId") UUID userId, @Param("activity") String activity,
            @Param("childId") UUID childId, @Param("sessionId") UUID sessionId);

    @Query("select count(distinct w.sessionId) from ActivityWorkRecord w where w.userId = :userId and w.activity = :activity"
            + " and w.tutorStudentId = :tutorStudentId and w.sessionId <> :sessionId")
    long countOtherSessionsOfTutorStudent(@Param("userId") UUID userId, @Param("activity") String activity,
            @Param("tutorStudentId") UUID tutorStudentId, @Param("sessionId") UUID sessionId);

    @Query("select count(distinct w.sessionId) from ActivityWorkRecord w where w.userId = :userId and w.activity = :activity"
            + " and w.childId is null and w.tutorStudentId is null and w.sessionId <> :sessionId")
    long countOtherSessionsOfAccount(@Param("userId") UUID userId, @Param("activity") String activity, @Param("sessionId") UUID sessionId);

    List<ActivityWorkRecord> findBySessionIdOrderByCreatedAtAsc(UUID sessionId);
    /** 리포트 알림 메일(ActivityReportMailService). 독후활동(꼬마 기자단·동화작가·로봇) 작품 중 이 세션의 마지막 것. */
    Optional<ActivityWorkRecord> findTopBySessionIdAndActivityInOrderByCreatedAtDesc(UUID sessionId, java.util.Collection<String> activities);

    /** 회원 탈퇴(AccountErasureService). */
    @Modifying
    @Query("delete from ActivityWorkRecord w where w.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
