package com.qstory.backend.completionsurvey.dto;

import java.util.Map;

/** 지금 쓰는 설문 문항. content는 {steps: [...], questions: {필드: {label, options, ...}}} 모양이다. */
public record CompletionSurveyFormResponse(int version, Map<String, Object> content) {}
