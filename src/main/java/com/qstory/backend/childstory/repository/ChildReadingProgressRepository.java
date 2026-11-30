package com.qstory.backend.childstory.repository;

import com.qstory.backend.childstory.entity.ChildReadingProgress;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChildReadingProgressRepository extends JpaRepository<ChildReadingProgress, UUID> {

    List<ChildReadingProgress> findByChild_IdOrderByUpdatedAtDesc(UUID childId);

    Optional<ChildReadingProgress> findByChild_IdAndStoryId(UUID childId, String storyId);

    /** 회원 탈퇴(AccountErasureService) - 아이 프로필 행은 가려진 채 남아 FK cascade가 돌지 않으므로 직접 지운다. */
    @Modifying
    @Query("delete from ChildReadingProgress x where x.child.id in "
            + "(select c.id from Child c where c.parent.id = :parentId)")
    int deleteAllOfParent(@Param("parentId") UUID parentId);
}
