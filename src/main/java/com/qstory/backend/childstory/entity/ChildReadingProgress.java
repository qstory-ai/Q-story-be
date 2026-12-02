package com.qstory.backend.childstory.entity;

import com.qstory.backend.parent.child.entity.Child;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.annotations.UuidGenerator;

/**
 * 아이 한 명이 이야기 하나를 어디까지 읽었는지. (child_id, story_id)마다 한 줄이다.
 * 서재의 읽는 중, 다 읽은 탭과 책 상세의 장 상태가 이 값을 본다. 리포트용 완주 기록(story_completion)과는 따로 둔다.
 * 그쪽은 완주한 회차마다 쌓이고, 여기는 지금 위치 하나만 남긴다.
 */
@Entity
@Table(name = "child_reading_progress", uniqueConstraints = @UniqueConstraint(columnNames = {"child_id", "story_id"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChildReadingProgress {

    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String COMPLETED = "COMPLETED";

    @Id
    @UuidGenerator
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "child_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Child child;

    /** bookmark와 같은 규약. story 테이블에 FK를 걸지 않는다. */
    @Column(name = "story_id", nullable = false, length = 64)
    private String storyId;

    /** 지금 읽는 장면. 완독하면 마지막으로 본 장면이 남는다. */
    @Column(name = "scene_id", length = 64)
    private String sceneId;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** 처음 완독한 때. 다시 읽기 시작해도 지우지 않는다. */
    @Column(name = "completed_at")
    private Instant completedAt;
}
