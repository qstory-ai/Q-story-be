package com.qstory.backend.org.repository;

import com.qstory.backend.org.entity.Organization;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrganizationRepository extends JpaRepository<Organization, UUID> {

    boolean existsByPublicInstitutionId(UUID publicInstitutionId);

    Optional<Organization> findByPublicInstitutionId(UUID publicInstitutionId);

    /** 기관이 "원아 보호자 동의를 받아 이용한다"를 확인했는지(A5). */
    boolean existsByIdAndGuardianConsentAckAtIsNotNull(UUID id);

    /** 관리자 이용권 변경이 결제 확인·다른 관리자 변경과 겹치지 않게 행을 잠그고 읽는다. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select o from Organization o where o.id = :id")
    Optional<Organization> lockById(@org.springframework.data.repository.query.Param("id") UUID id);
}
