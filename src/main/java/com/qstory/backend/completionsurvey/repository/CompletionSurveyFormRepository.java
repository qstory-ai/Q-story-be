package com.qstory.backend.completionsurvey.repository;

import com.qstory.backend.completionsurvey.entity.CompletionSurveyForm;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompletionSurveyFormRepository extends JpaRepository<CompletionSurveyForm, Integer> {
    Optional<CompletionSurveyForm> findFirstByActiveTrue();
}
