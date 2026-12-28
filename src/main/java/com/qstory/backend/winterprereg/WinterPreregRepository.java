package com.qstory.backend.winterprereg;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface WinterPreregRepository extends JpaRepository<WinterPrereg, UUID> {

    /** 취소하지 않은 신청 중 이 이메일(소문자)의 것. 부분 유일 인덱스라 많아야 하나다. */
    Optional<WinterPrereg> findFirstByEventCodeAndEmailAndCanceledAtIsNull(String eventCode, String email);

    /** 취소하지 않은 신청 중 이 계정에 이어진 것. 계정 이메일을 바꿨다면 둘 이상일 수 있어 최근 것부터. */
    List<WinterPrereg> findByEventCodeAndUserIdAndCanceledAtIsNullOrderByCreatedAtDesc(String eventCode, UUID userId);

    /** 관리자 목록. 취소한 신청까지 최근 것부터. */
    List<WinterPrereg> findByEventCodeOrderByCreatedAtDesc(String eventCode);

    /** 신청 확인 메일을 보낸 뒤 메일 풀에서 부른다. */
    @Transactional
    @Modifying
    @Query("update WinterPrereg w set w.confirmationSentAt = :at where w.id = :id")
    int markConfirmationSent(@Param("id") UUID id, @Param("at") Instant at);
}
