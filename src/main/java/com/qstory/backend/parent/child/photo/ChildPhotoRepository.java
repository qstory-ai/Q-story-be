package com.qstory.backend.parent.child.photo;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChildPhotoRepository extends JpaRepository<ChildPhoto, UUID> {
}
