package com.qstory.backend.story.repository;

import com.qstory.backend.story.entity.Story;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface StoryRepository extends JpaRepository<Story, String> {

    /**
     * 서재 정렬용 숫자(db/schema/118). 이야기마다 한 줄이다.
     * popularity는 그 이야기를 읽기 시작한 아이 수다. child_reading_progress는 (아이, 이야기)마다 한 줄이라 줄 수가 곧 아이 수다.
     * 아이 한 명 한 명의 기록은 내보내지 않고 이야기별 합계만 센다.
     */
    @Query("select s.id as storyId, s.publishedAt as publishedAt, "
            + "(select count(p) from ChildReadingProgress p where p.storyId = s.id) as popularity from Story s")
    List<CatalogStats> catalogStats();

    interface CatalogStats {
        String getStoryId();
        Instant getPublishedAt();
        Long getPopularity();
    }
}
