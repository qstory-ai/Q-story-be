package com.qstory.backend.winteradventure;

import com.qstory.backend.winterorder.WinterAdventure;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WinterAdventureStepRepository extends JpaRepository<WinterAdventureStep, UUID> {

    List<WinterAdventureStep> findByChild_IdInOrderByCompletedAtAsc(Collection<UUID> childIds);

    /** 관리자 리포트 목록. */
    List<WinterAdventureStep> findByWeekOrderByCompletedAtAsc(int week);

    /** 정리 글 자동 생성이 최근에 바뀐 기록만 훑을 때 쓴다. */
    List<WinterAdventureStep> findByUpdatedAtAfterOrderByUpdatedAtAsc(Instant after);

    Optional<WinterAdventureStep> findByChild_IdAndWeekAndStep(UUID childId, int week, WinterAdventure.Step step);
}
