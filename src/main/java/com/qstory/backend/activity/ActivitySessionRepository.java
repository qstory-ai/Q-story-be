package com.qstory.backend.activity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ActivitySessionRepository extends JpaRepository<ActivitySession, UUID> {

    /** Serialize turn numbering and question/answer pairing within one activity. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ActivitySession s where s.id = :id")
    Optional<ActivitySession> findByIdForUpdate(@Param("id") UUID id);

    /** 처음 들어온 발화가 세션을 만든다. 같은 id가 이미 있으면 그대로 둔다(누가 먼저 만들었는지 바꾸지 않는다). */
    @Modifying
    @Query(value = """
            insert into public.activity_session (id, story_id, activity, user_id, user_role, child_id, tutor_student_id,
                lesson_id, status, started_at)
            values (:id, :storyId, :activity, :userId, :userRole, :childId, :tutorStudentId, :lessonId, 'IN_PROGRESS', :now)
            on conflict (id) do nothing
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("storyId") String storyId, @Param("activity") String activity,
            @Param("userId") UUID userId, @Param("userRole") String userRole, @Param("childId") UUID childId,
            @Param("tutorStudentId") UUID tutorStudentId, @Param("lessonId") UUID lessonId, @Param("now") Instant now);

    /** 목록 조회. 부른 사용자가 남긴 세션만 최근 순으로 읽고, 활동 · 아이 · 학생 조건은 서비스가 거른다. */
    List<ActivitySession> findTop200ByUserIdOrderByStartedAtDesc(UUID userId);

    /** 보호자가 연결된 학생의 세션을 볼 때. 학생 id 목록은 서버가 연결 관계로 정한다. */
    List<ActivitySession> findTop200ByTutorStudentIdInOrderByStartedAtDesc(List<UUID> studentIds);

    /** Exact report links must remain readable even after 200 newer activities. The server supplies linked ids. */
    @Query(value = """
            select s.* from public.activity_session s
            where (s.user_id = :userId or s.tutor_student_id in (:studentIds))
              and exists (select 1 from public.activity_work w where w.session_id = s.id
                and w.layout ->> 'readingSessionRef' = :readingRef)
            order by s.started_at desc
            """, nativeQuery = true)
    List<ActivitySession> findForReadingReport(@Param("userId") UUID userId,
            @Param("studentIds") List<UUID> studentIds, @Param("readingRef") String readingRef);

    @Modifying
    @Query("delete from ActivitySession s where s.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);

    @Modifying
    @Query("delete from ActivitySession s where s.startedAt < :cutoff")
    int deleteAllWithStartedAtBefore(@Param("cutoff") Instant cutoff);
}
