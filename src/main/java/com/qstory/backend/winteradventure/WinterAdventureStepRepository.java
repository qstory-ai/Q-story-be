package com.qstory.backend.winteradventure;

import com.qstory.backend.winterorder.WinterAdventure;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WinterAdventureStepRepository extends JpaRepository<WinterAdventureStep, UUID> {

    List<WinterAdventureStep> findByChild_IdInOrderByCompletedAtAsc(Collection<UUID> childIds);

    Optional<WinterAdventureStep> findByChild_IdAndWeekAndStep(UUID childId, int week, WinterAdventure.Step step);
}
