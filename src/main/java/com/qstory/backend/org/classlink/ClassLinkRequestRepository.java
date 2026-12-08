package com.qstory.backend.org.classlink;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClassLinkRequestRepository extends JpaRepository<ClassLinkRequest, UUID> {

    Optional<ClassLinkRequest> findFirstByTutorStudent_IdAndParentUser_IdAndStatus(
            UUID tutorStudentId, UUID parentUserId, ClassLinkRequest.Status status);

    List<ClassLinkRequest> findByClassGroup_IdAndStatusOrderByCreatedAtAsc(UUID classGroupId, ClassLinkRequest.Status status);
}
