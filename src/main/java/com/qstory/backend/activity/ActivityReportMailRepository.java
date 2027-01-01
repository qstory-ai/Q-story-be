package com.qstory.backend.activity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityReportMailRepository extends JpaRepository<ActivityReportMail, UUID> {
    boolean existsByWorkId(UUID workId);
    Optional<ActivityReportMail> findByWorkId(UUID workId);
    Optional<ActivityReportMail> findByReportKey(String reportKey);
    List<ActivityReportMail> findBySessionId(UUID sessionId);
}
