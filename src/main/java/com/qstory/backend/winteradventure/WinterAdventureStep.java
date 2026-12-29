package com.qstory.backend.winteradventure;

import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.winterorder.WinterAdventure;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

/** 아이가 마친 모험 한 번(196). 아이·주차·요일마다 한 줄이다. */
@Entity
@Table(name = "winter_adventure_step")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WinterAdventureStep {

    @Id
    @UuidGenerator
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "child_id", nullable = false)
    private Child child;

    /** 196·198에서 smallint로 만들었다. 이게 없으면 int(integer)로 보고 부팅 검증에서 막힌다. */
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(nullable = false)
    private int week;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "text")
    private WinterAdventure.Step step;

    @Column(name = "story_id")
    private String storyId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "completed_at", nullable = false)
    private Instant completedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
