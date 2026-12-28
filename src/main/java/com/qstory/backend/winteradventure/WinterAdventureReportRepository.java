package com.qstory.backend.winteradventure;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WinterAdventureReportRepository extends JpaRepository<WinterAdventureReport, UUID> {

    Optional<WinterAdventureReport> findByChild_IdAndWeek(UUID childId, int week);
}
