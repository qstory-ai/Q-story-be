package com.qstory.backend.conversationrecord.repository;

import com.qstory.backend.conversationrecord.entity.ConversationRecord;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * insert와 보존 만료 삭제, 그리고 활동 결과를 만들 때의 세션 조회만 쓴다. 조회 메서드를 더 추가하기 전에 그 조회가
 * 어떤 권한 모델로 누구에게 보이는지부터 정해야 한다 - 이 테이블은 아이의 발화 원문을 담는다.
 *
 * <p>세션 조회는 세션 id(프론트가 활동마다 새로 만드는 UUID)와 남긴 사용자가 모두 맞는 행만 돌려준다.
 * 로그인 사용자는 user_id가 같은 행, 익명 체험은 user_id가 비어 있는 행이다.
 */
public interface ConversationRecordRepository extends JpaRepository<ConversationRecord, UUID> {

    List<ConversationRecord> findTop40BySessionIdAndActivityAndUserIdOrderByRecordedAtDesc(UUID sessionId, String activity, UUID userId);

    List<ConversationRecord> findTop40BySessionIdAndActivityAndUserIdIsNullOrderByRecordedAtDesc(UUID sessionId, String activity);

    @Modifying
    @Query("delete from ConversationRecord r where r.recordedAt < :cutoff")
    int deleteAllWithRecordedAtBefore(@Param("cutoff") Instant cutoff);

    /** 회원 탈퇴(AccountErasureService) - 계정 행은 익명화로 남으므로 FK cascade가 돌지 않아 직접 지운다. */
    @Modifying
    @Query("delete from ConversationRecord x where x.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
