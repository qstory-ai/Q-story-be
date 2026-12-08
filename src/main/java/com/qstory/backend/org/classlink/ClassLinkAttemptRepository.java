package com.qstory.backend.org.classlink;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClassLinkAttemptRepository extends JpaRepository<ClassLinkAttempt, UUID> {

    Optional<ClassLinkAttempt> findByParentUser_IdAndTutorStudent_Id(UUID parentUserId, UUID tutorStudentId);
}
