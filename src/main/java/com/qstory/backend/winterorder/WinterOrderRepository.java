package com.qstory.backend.winterorder;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WinterOrderRepository extends JpaRepository<WinterOrder, UUID> {

    /** 이 계정의 가장 최근 주문. */
    Optional<WinterOrder> findFirstByEventCodeAndUserIdOrderByCreatedAtDesc(String eventCode, UUID userId);

    Optional<WinterOrder> findFirstByEventCodeAndUserIdAndStatusIn(String eventCode, UUID userId,
            Collection<WinterOrderStatus> statuses);

    /** 관리자 사전신청 목록에서 신청마다 이어진 주문을 찾을 때 쓴다. */
    List<WinterOrder> findByEventCode(String eventCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from WinterOrder o where o.id = :id")
    Optional<WinterOrder> lockById(@Param("id") UUID id);

    /** 입금 기한이 지난 입금 대기 주문. */
    List<WinterOrder> findByStatusAndDepositDeadlineAtBefore(WinterOrderStatus status, Instant now);

    /** 오늘 이용 중인 주문. 1일 차가 오늘 이전이고 마지막 날이 오늘 이후다. */
    @Query("select o from WinterOrder o where o.eventCode = :eventCode and o.status in :statuses"
            + " and o.accessStartsOn <= :today and o.accessEndsOn >= :today order by o.accessStartsOn")
    List<WinterOrder> findInUse(@Param("eventCode") String eventCode,
            @Param("statuses") Collection<WinterOrderStatus> statuses, @Param("today") java.time.LocalDate today);

    @Query(value = "select nextval('public.winter_order_no_seq')", nativeQuery = true)
    long nextOrderNo();

    /** 관리자 목록. 상태가 비면 전부, 검색어는 주문번호·계정 이메일·입금자 이름에서 찾는다. */
    @Query("select o from WinterOrder o where o.eventCode = :eventCode"
            + " and (:status is null or o.status = :status)"
            + " and (:q is null or lower(o.orderNo) like :q or lower(coalesce(o.accountEmail, '')) like :q"
            + "      or lower(coalesce(o.depositorName, '')) like :q)"
            + " order by o.createdAt desc")
    List<WinterOrder> search(@Param("eventCode") String eventCode, @Param("status") WinterOrderStatus status,
            @Param("q") String q, Pageable pageable);
}
