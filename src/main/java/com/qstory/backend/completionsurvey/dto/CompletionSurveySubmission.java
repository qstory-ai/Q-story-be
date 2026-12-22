package com.qstory.backend.completionsurvey.dto;

import java.util.List;

/** 완주 후 부모 리포트 화면에서 남기는 "1분 체험 후기" 제출 한 건(completion-survey-modal.tsx 문항과 1:1). */
public record CompletionSurveySubmission(
        String storyId,
        String childAgeBand,
        Integer childEngagement,
        String inputUnderstanding,
        String helpNeeded,
        List<String> childReactions,
        List<String> disruptions,
        Integer reportHelpfulness,
        String bestAspect,
        String topPriority,
        String retryInterest,
        String oneLineReview,
        String reviewUsageConsent,
        String wantsNextStories,
        String contact,
        String contactConsent,
        /** 화면이 그린 문항 버전(GET /v1/completion-surveys/form). 예전 앱은 보내지 않는다. */
        Integer formVersion,
        /** 새 전화 인터뷰 문항: YES / NO / SKIPPED. null은 구버전 체험단 양식이다. */
        String interviewParticipation,
        String interviewPhone,
        Boolean interviewContactConsent,
        /** 앱이 판정한 접속 구분(beta/qa/dev). QA 주소나 QA·STAFF 계정의 후기는 통계에서 뺀다. 없으면 BETA. */
        String trafficType,
        /** 오늘 누가 체험했는지: CHILD(아이가 직접 이용) / GUARDIAN_ONLY(보호자만 둘러봄). 예전 앱은 보내지 않는다. */
        String experiencedBy,
        /** 문항 묶음. "SHORT_V1"은 웹사이트 개편 시안(객관식 5문항) 양식이다. 없으면 예전 양식이다. */
        String surveySchema,
        /** SHORT_V1 1번 "아이는 얼마나 즐겁게 이용했나요?" 답. */
        String childEnjoyment,
        /** 체험 화면에서 낸 후기면 그 체험 번호와 토큰(134). 가입하며 체험을 가져가면 후기도 그 계정과 이어진다. 없으면 익명 그대로다. */
        java.util.UUID trialId,
        String trialToken,
        /** SHORT_V1 전화 인터뷰를 신청할 때 받는 보호자 성함(12-22 검수). 누구에게 전화하는지 알려고 받는다. */
        String interviewName,
        /** SHORT_V1 두 갈래 공통으로 묻는 보호자 성함(179, 12-22 시안 2921:2418). 예전 앱은 보내지 않는다. */
        String guardianName) {}
