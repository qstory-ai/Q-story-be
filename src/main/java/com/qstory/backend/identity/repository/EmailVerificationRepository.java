package com.qstory.backend.identity.repository;

import com.qstory.backend.identity.entity.EmailVerification;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {

    Optional<EmailVerification> findTopByEmailOrderByCreatedAtDesc(String email);

    long countByEmailAndCreatedAtAfter(String email, Instant since);

    /** 코드 확인 - 같은 행에 동시에 들어온 시도가 틀린 횟수를 덮어쓰지 않게 잠근다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from EmailVerification v where v.id = :id")
    Optional<EmailVerification> lockById(@Param("id") UUID id);

    /** 가입 - 같은 토큰으로 두 계정이 생기지 않게 잠근다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from EmailVerification v where v.tokenHash = :tokenHash")
    Optional<EmailVerification> lockByTokenHash(@Param("tokenHash") String tokenHash);

    @Modifying
    @Query("delete from EmailVerification v where v.createdAt < :before")
    int deleteCreatedBefore(@Param("before") Instant before);
}
