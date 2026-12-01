package com.qstory.backend.activity;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CredentialTemplateRepository extends JpaRepository<CredentialTemplate, UUID> {
    /** 활성 기본 템플릿과 이 이야기의 활성 덮어쓰기 템플릿을 함께 읽는다. */
    @Query("select t from CredentialTemplate t where t.active = true and (t.storyId is null or t.storyId = :storyId)")
    List<CredentialTemplate> findActiveFor(@Param("storyId") String storyId);
}
