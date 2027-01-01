package com.qstory.backend.storyreport.repository;

import com.qstory.backend.storyreport.entity.StoryCompletion;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StoryCompletionRepository extends JpaRepository<StoryCompletion, UUID> {

    java.util.Optional<StoryCompletion> findByParentReportToken(String token);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from StoryCompletion c where c.id = :id")
    java.util.Optional<StoryCompletion> lockById(@Param("id") UUID id);

    /** Date-bounded export without the recent-list limit of 50. */
    @EntityGraph(attributePaths = {"user", "tutorStudent"})
    @Query("select c from StoryCompletion c where c.classGroup.id = :classId "
            + "and c.groupSession = false and c.tutorStudent is not null "
            + "and (:userId is null or c.user.id = :userId) "
            + "and c.completedAt >= :from and c.completedAt < :until order by c.completedAt desc, c.id")
    List<StoryCompletion> findIndividualClassReportsBetween(
            @Param("classId") UUID classId, @Param("userId") UUID userId,
            @Param("from") java.time.Instant from, @Param("until") java.time.Instant until);

    List<StoryCompletion> findByUser_IdOrderByCompletedAtDesc(UUID userId);

    /** 최근 N회 누적 트렌드 계산용 - user_id, completed_at desc 복합 인덱스로 커버된다. */
    List<StoryCompletion> findByUser_IdOrderByCompletedAtDesc(UUID userId, Pageable pageable);

    /** 수업 하나의 완주 기록 - LessonController가 수업 소유를 먼저 확인한 뒤 호출한다. */
    List<StoryCompletion> findByLesson_IdOrderByCompletedAtDesc(UUID lessonId);

    /**
     * 반 수업 기록(가정 기록 제외) 최신순 - 호출자가 반을 볼 수 있는지 먼저 확인한 뒤 호출한다. classGroup이 있는
     * 기록 중 수업 세션(반 수업·개별 수업)만.
     */
    @EntityGraph(attributePaths = {"user"})
    @Query("select c from StoryCompletion c where c.classGroup.id = :classId and "
            + "(c.groupSession = true or c.lesson is not null or c.tutorStudent is not null or c.participants is not empty) "
            + "order by c.completedAt desc")
    List<StoryCompletion> findClassReports(@Param("classId") UUID classId, Pageable pageable);

    /** 위와 같되 한 선생님이 진행한 기록만 - 담임 선생님은 자기 기록만 본다. */
    @EntityGraph(attributePaths = {"user"})
    @Query("select c from StoryCompletion c where c.classGroup.id = :classId and c.user.id = :userId and "
            + "(c.groupSession = true or c.lesson is not null or c.tutorStudent is not null or c.participants is not empty) "
            + "order by c.completedAt desc")
    List<StoryCompletion> findClassReportsByUser(
            @Param("classId") UUID classId, @Param("userId") UUID userId, Pageable pageable);

    /**
     * 지난 담임(076)이 이 반에서 진행한 수업의 참여 학생 - 지난 담임에게는 자기가 가르친 학생만 반 명단에 보인다.
     */
    @Query(value = "select distinct p.tutor_student_id from story_completion_participant p "
            + "join story_completion c on c.id = p.completion_id "
            + "where c.class_group_id = :classId and c.user_id = :userId", nativeQuery = true)
    List<UUID> findParticipantIdsOfClassSessionsByUser(@Param("classId") UUID classId, @Param("userId") UUID userId);

    /** 특정 학생이 참여한 선생님 세션(개별·반 수업) - TutorController가 그 학생을 소유했는지 먼저 확인한 뒤 호출한다. */
    @Query("select c from StoryCompletion c join c.participants p where p.id = :studentId order by c.completedAt desc")
    List<StoryCompletion> findByParticipant(@Param("studentId") UUID studentId);

    /**
     * 지금 연결된 부모가 참여 학생 경로로 이 기록을 볼 수 있는가(보안 점검 H3) - 개별 수업 기록은 연결한 날(linked_at) 이후 것만.
     * 반 명단에서 남의 아이를 골라 잇기만 하면 그 아이의 지난 개별 수업 리포트를 모두 읽던 문제를 막는다(연결을 풀 때 남기는
     * keepParentAccess와 같은 기준). 반 수업 기록(group_session)은 Q-39대로 연결 전 것도 보인다 - 아이 말 원문은 빼고 보인다.
     * linked_at이 없는 예전 연결(058 백필 전)은 기간을 알 수 없어 그대로 둔다.
     */
    String LINKED_PARENT_SEES_RECORD = "(s.linked_parent_user_id = :parentId and (c.group_session = true "
            + "or s.linked_at is null or c.completed_at >= s.linked_at))";

    /**
     * 부모가 받는 "수업 리포트"의 (기록 id, 우리 아이 이름) - 참여 학생의 지금 연결된 부모이거나(개별 수업은 연결한 뒤 것만),
     * 연결을 풀 때 남겨 둔 부모(060 parent_user_id)면 보인다. 가정 완주 기록(참여 학생 없음)은 절대 섞이지 않는다.
     */
    @Query(value = "select cast(p.completion_id as varchar), s.name from story_completion_participant p "
            + "join tutor_student s on s.id = p.tutor_student_id "
            + "join story_completion c on c.id = p.completion_id "
            + "where " + LINKED_PARENT_SEES_RECORD + " or p.parent_user_id = :parentId", nativeQuery = true)
    List<Object[]> findVisibleParticipantNames(@Param("parentId") UUID parentId);

    /**
     * 학생 s가 기록 c의 반 학생으로 그 반 수업 기록을 볼 수 있는가(Q-39, 076) - 지금 그 반 학생(졸업 전)이면 날짜 제한
     * 없이, 그 반을 떠났으면(다른 반으로 옮김·졸업) 떠난 날까지의 기록만. 떠난 구간은 tutor_student_class_history에 있다.
     */
    String CLASS_MEMBER_SEES_SESSION = "((s.class_group_id = c.class_group_id and s.graduated_at is null) "
            + "or exists (select 1 from tutor_student_class_history h where h.tutor_student_id = s.id "
            + "and h.class_group_id = c.class_group_id and h.ended_at is not null and c.completed_at <= h.ended_at))";

    /**
     * 수업에서 만난 동화의 가정 체험권. QR로 연결한 개별 기록과 부모에게 공개되는 반 수업을 같은 기준으로 읽는다.
     * 이용권/결제 상태를 바꾸지 않고 작품 id만 반환한다. 가정 기록이나 다른 반의 개별 기록은 근거가 될 수 없다.
     * 반을 떠나며 보존한 참여 기록도 포함하므로 이미 받은 수업의 가정 체험은 계속 이용할 수 있다.
     */
    @Query(value = "select c.story_id from story_completion c "
            + "join story_completion_participant p on p.completion_id = c.id "
            + "join tutor_student s on s.id = p.tutor_student_id "
            + "where (s.deleted_at is null and " + LINKED_PARENT_SEES_RECORD + ") or p.parent_user_id = :parentId "
            + "union select c.story_id from story_completion c "
            + "join tutor_student s on s.deleted_at is null and s.linked_parent_user_id = :parentId "
            + "where c.group_session = true and " + CLASS_MEMBER_SEES_SESSION, nativeQuery = true)
    List<String> findHomeExperienceStoryIds(@Param("parentId") UUID parentId);

    /**
     * 반에 연결된 부모가 보는 반 수업 기록(Q-39) - 부모가 그 반의 학생(미삭제)에 연결돼 있으면 연결한 날 이전 수업까지
     * 반 수업 기록(group_session)을 모두 본다. 참여 학생 스냅샷에 없어도(수업 뒤에 들어온 아이) 보인다. 아이가 다른 반으로
     * 옮겼거나 졸업했으면 그 반의 기록은 떠난 날까지만 보인다(076). 이름은 이 부모에게 연결된 그 반 학생 이름.
     */
    @Query(value = "select cast(c.id as varchar), s.name from story_completion c "
            + "join tutor_student s on s.deleted_at is null and s.linked_parent_user_id = :parentId "
            + "where c.group_session = true and " + CLASS_MEMBER_SEES_SESSION, nativeQuery = true)
    List<Object[]> findVisibleClassSessionNames(@Param("parentId") UUID parentId);

    /** 상세 열람 권한 - 호출자가 이 반 수업 기록의 반에 연결된 부모인가(Q-39 - 지금 반이면 날짜 제한 없음, 076). */
    @Query(value = "select exists (select 1 from story_completion c "
            + "join tutor_student s on s.deleted_at is null and s.linked_parent_user_id = :parentId "
            + "where c.id = :completionId and c.group_session = true and " + CLASS_MEMBER_SEES_SESSION + ")",
            nativeQuery = true)
    boolean isVisibleToClassParent(@Param("completionId") UUID completionId, @Param("parentId") UUID parentId);

    /**
     * "아이랑 다시 읽기"가 고를 부모의 아이(Q-39) - 이 기록의 참여 학생이거나 이 기록의 반 학생 중 부모에게 연결된
     * 학생의 아이 프로필(id, 이름).
     */
    @Query(value = "select distinct cast(ch.id as varchar), ch.name from tutor_student s "
            + "join parent_child ch on ch.id = s.child_id "
            + "join story_completion c on c.id = :completionId "
            + "where s.deleted_at is null and s.linked_parent_user_id = :parentId and ("
            + "s.id in (select p.tutor_student_id from story_completion_participant p where p.completion_id = c.id) "
            + "or " + CLASS_MEMBER_SEES_SESSION + ")", nativeQuery = true)
    List<Object[]> findLinkedChildren(@Param("completionId") UUID completionId, @Param("parentId") UUID parentId);

    @EntityGraph(attributePaths = {"user", "classGroup", "classGroup.organization"})
    List<StoryCompletion> findByIdInOrderByCompletedAtDesc(java.util.Collection<UUID> ids);

    /**
     * 상세 열람 권한 - 호출자가 이 세션 참여 학생의 연결된(개별 수업은 연결한 뒤 기록만, LINKED_PARENT_SEES_RECORD) 또는
     * 연결을 풀기 전 연결됐던 부모인가.
     */
    @Query(value = "select exists (select 1 from story_completion_participant p "
            + "join tutor_student s on s.id = p.tutor_student_id "
            + "join story_completion c on c.id = p.completion_id "
            + "where p.completion_id = :completionId "
            + "and (" + LINKED_PARENT_SEES_RECORD + " or p.parent_user_id = :parentId))", nativeQuery = true)
    boolean isVisibleToLinkedParent(@Param("completionId") UUID completionId, @Param("parentId") UUID parentId);

    /**
     * 학부모가 아이를 반에서 뺄 때 - 그 학생이 참여한 수업 중 이 학부모가 연결돼 있던 동안(linkedSince 이후)의
     * 기록마다 학부모를 남겨, 연결을 풀어도 그 리포트는 계속 보이게 한다. 연결 전 기록까지 남기면 남의 아이를 잠깐
     * 골라 잇고 빠지는 것만으로 그 아이의 지난 리포트를 영구히 보게 된다. 이미 다른 학부모가 남아 있는 행은 그대로 둔다.
     */
    @org.springframework.data.jpa.repository.Modifying
    @Query(value = "update story_completion_participant p set parent_user_id = :parentId "
            + "from story_completion c "
            + "where c.id = p.completion_id and p.tutor_student_id = :studentId and p.parent_user_id is null "
            + "and c.completed_at >= :linkedSince", nativeQuery = true)
    int keepParentAccess(
            @Param("studentId") UUID studentId, @Param("parentId") UUID parentId,
            @Param("linkedSince") java.time.Instant linkedSince);

    /** 부모의 아이별 가정 기록 - 선생님 수업은 "수업 리포트"에서 따로 보므로 여기 섞지 않는다. */
    List<StoryCompletion> findByUser_IdAndChild_IdOrderByCompletedAtDesc(UUID userId, UUID childId);

    List<StoryCompletion> findByUser_IdAndChild_IdOrderByCompletedAtDesc(UUID userId, UUID childId, Pageable pageable);

    /**
     * 리포트 알림 메일(ActivityReportMailService)이 독서 회차에 맞는 리포트를 찾을 때. [id, session_id] 최근 순.
     * 회차 키는 session_id의 해시라 해시를 비교하려고 id와 함께 읽는다.
     */
    @Query("select c.id, c.sessionId from StoryCompletion c where c.user.id = :userId and c.storyId = :storyId"
            + " and c.sessionId is not null order by c.createdAt desc")
    List<Object[]> findRecentSessionIds(@Param("userId") UUID userId, @Param("storyId") String storyId, Pageable pageable);

    /** 멱등 저장 - 같은 세션(conversationId)으로 이미 저장된 기록(053). 호출자 본인 것만. */
    List<StoryCompletion> findBySessionIdAndUser_IdOrderByCreatedAtAsc(UUID sessionId, UUID userId);

    /** 기관 전체 완주 수 - 저장 시점에 스냅샷된 organization_id 기준(선생님의 기관 반 수업 포함). */
    long countByOrganization_Id(UUID organizationId);
    /** 기관 전체 최근 완주 목록 - 이용 현황 최근 활동 카드용. 같은 스냅샷 기준. */
    @EntityGraph(attributePaths = {"user", "tutorStudent", "classGroup"})
    List<StoryCompletion> findByOrganization_IdOrderByCompletedAtDesc(UUID organizationId, Pageable pageable);

    /** Full organization aggregate report. The graph prevents one query per completion/class membership. */
    @EntityGraph(attributePaths = {"classGroup"})
    List<StoryCompletion> findByOrganization_IdOrderByCompletedAtDesc(UUID organizationId);

    /** 회원 탈퇴 - 보호자의 가정 세션(수업·반 없는 기록). 반 수업 기록은 남긴다. */
    @Modifying
    @Query("delete from StoryCompletion c where c.user.id = :parentId and c.lesson is null and c.classGroup is null")
    int deleteHomeSessionsOf(@Param("parentId") UUID parentId);

    /**
     * 회원 탈퇴 - 반을 떠난 뒤에도 지난 반 수업 리포트를 보도록 남겨 둔 보호자 열람 권한(060)만 비운다. 참여 행
     * 자체는 반 수업 기록의 참여자 명단이라 지우지 않는다.
     */
    @Modifying
    @Query(value = "update story_completion_participant set parent_user_id = null where parent_user_id = :parentId",
            nativeQuery = true)
    int clearParentAccessOf(@Param("parentId") UUID parentId);

    /**
     * 회원 탈퇴 - 기관과 닿지 않는 선생님 기록만. organization 스냅샷이 비어 있어도(백필 전 기록) 기관 반이나 기관
     * 반 수업에 묶인 기록은 남긴다. 반·수업이 없으면 null 비교로 빠지지 않게 "is null or id in (서브쿼리)"로 쓴다.
     */
    @Modifying
    @Query("delete from StoryCompletion c where c.user.id = :tutorId and c.organization is null "
            + "and (c.classGroup is null or c.classGroup.id in "
            + "(select g.id from ClassGroup g where g.organization is null)) "
            + "and (c.lesson is null or c.lesson.id in "
            + "(select l.id from Lesson l where l.classGroup is null or l.classGroup.id in "
            + "(select lg.id from ClassGroup lg where lg.organization is null)))")
    int deletePersonalSessionsOfTutor(@Param("tutorId") UUID tutorId);
}
