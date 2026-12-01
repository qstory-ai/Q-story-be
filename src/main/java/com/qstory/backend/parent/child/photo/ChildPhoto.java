package com.qstory.backend.parent.child.photo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 아이 프로필 사진(114). 아이 한 명에 한 장. 아이가 지워지면 같이 지워진다. */
@Entity
@Table(name = "child_photo")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ChildPhoto {

    @Id
    @Column(name = "child_id")
    private UUID childId;

    @Column(nullable = false)
    private byte[] content;

    @Column(name = "content_type", nullable = false)
    private String contentType;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
