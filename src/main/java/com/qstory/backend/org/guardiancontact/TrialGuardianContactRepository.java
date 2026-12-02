package com.qstory.backend.org.guardiancontact;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TrialGuardianContactRepository extends JpaRepository<TrialGuardianContact, UUID> {

    /** 운영진 목록. 학생·반·기관을 같이 읽고, 지워진 학생은 뺀다. 최신순. */
    @Query("select c from TrialGuardianContact c join fetch c.student s left join fetch s.classGroup g "
            + "left join fetch g.organization left join fetch s.linkedParentUser "
            + "where c.createdAt >= :since and s.deletedAt is null order by c.createdAt desc")
    List<TrialGuardianContact> findRecent(@Param("since") Instant since);

    @Modifying
    @Query("update TrialGuardianContact c set c.sentAt = :sentAt where c.id in :ids")
    int markSent(@Param("ids") Collection<UUID> ids, @Param("sentAt") Instant sentAt);

    @Modifying
    @Query("delete from TrialGuardianContact c where c.createdAt < :cutoff")
    int deleteAllWithCreatedAtBefore(@Param("cutoff") Instant cutoff);
}
