package com.qstory.backend.activity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** 목록은 부른 사용자가 남긴 행만 읽는다. 아이 · 학생 id는 요청 값이라 사용자 조건과 함께 쓴다(activity_work와 같다). */
public interface CredentialIssueRepository extends JpaRepository<CredentialIssue, UUID> {
    /** 같은 활동 세션에서 이미 받은 장. 작품을 다시 만들면 새로 쌓지 않고 이 장을 고친다. */
    Optional<CredentialIssue> findTopBySessionIdAndUserIdAndJobAndKindOrderByIssuedAtDesc(UUID sessionId, UUID userId, String job, String kind);

    List<CredentialIssue> findTop100ByUserIdAndChildIdOrderByIssuedAtDesc(UUID userId, UUID childId);
    List<CredentialIssue> findTop100ByUserIdAndTutorStudentIdOrderByIssuedAtDesc(UUID userId, UUID tutorStudentId);
    List<CredentialIssue> findTop100ByUserIdAndChildIdIsNullAndTutorStudentIdIsNullOrderByIssuedAtDesc(UUID userId);
}
