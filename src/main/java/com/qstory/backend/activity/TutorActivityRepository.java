package com.qstory.backend.activity;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TutorActivityRepository extends JpaRepository<TutorActivity, UUID> {
    List<TutorActivity> findTop50ByOwnerIdAndStoryIdOrderByCreatedAtDesc(UUID ownerId, String storyId);
}
