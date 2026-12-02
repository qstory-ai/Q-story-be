package com.qstory.backend.childstory.repository;

import com.qstory.backend.childstory.entity.ChildStoryActivity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChildStoryActivityRepository extends JpaRepository<ChildStoryActivity, UUID> {

    List<ChildStoryActivity> findByChild_IdOrderByCreatedAtDesc(UUID childId, Pageable pageable);

    List<ChildStoryActivity> findByChild_IdAndStoryIdOrderByCreatedAtDesc(
            UUID childId, String storyId, Pageable pageable);

    /** 회원 탈퇴(AccountErasureService) - 아이가 말한 내용이 들어 있어 남기지 않는다. */
    @Modifying
    @Query("delete from ChildStoryActivity x where x.child.id in "
            + "(select c.id from Child c where c.parent.id = :parentId)")
    int deleteAllOfParent(@Param("parentId") UUID parentId);
}
