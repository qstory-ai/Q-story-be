package com.qstory.backend.activity;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityContentRepository extends JpaRepository<ActivityContent, UUID> {
    /** 기본 문구 행과 이 이야기의 덮어쓰기 행을 함께 읽는다. */
    List<ActivityContent> findByStoryIdIsNullOrStoryId(String storyId);
}
