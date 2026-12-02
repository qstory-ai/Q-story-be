package com.qstory.backend.activity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityTurnRepository extends JpaRepository<ActivityTurn, UUID> {
    Optional<ActivityTurn> findTopBySessionIdOrderBySeqDesc(UUID sessionId);
    List<ActivityTurn> findBySessionIdOrderBySeqAsc(UUID sessionId);
}
