package com.qstory.backend.winteradventure;

import com.qstory.backend.winterorder.WinterAdventure;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WinterAdventureDraftRepository extends JpaRepository<WinterAdventureDraft, UUID> {

    Optional<WinterAdventureDraft> findByChild_IdAndWeekAndStep(UUID childId, int week, WinterAdventure.Step step);
}
