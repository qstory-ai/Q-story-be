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

/** 하다 만 모험 한 번(204). 아이·주차·요일마다 한 줄이다. payload는 화면 위치와 그때까지 한 대답이다. */
@Entity
@Table(name = "winter_adventure_draft")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WinterAdventureDraft {

    @Id
    @UuidGenerator
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "child_id", nullable = false)
    private Child child;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(nullable = false)
    private int week;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, columnDefinition = "text")
    private WinterAdventure.Step step;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
