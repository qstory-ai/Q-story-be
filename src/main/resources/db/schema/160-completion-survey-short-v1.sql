-- 1분 후기를 웹사이트 개편 시안(객관식 5문항) 양식으로 바꾼다. 화면은 survey_schema = 'SHORT_V1'로 보낸다.
-- 새 양식에는 리포트 도움 점수와 후기 공개 동의 문항이 없다. 나이도 이미 아는 아이면 묻지 않는다.
-- 그래서 세 칸의 not null을 푼다. 예전 양식(survey_schema가 null)은 서비스(CompletionSurveyService)가 여전히 필수로 검사한다.
alter table public.completion_surveys
    alter column child_age_band drop not null,
    alter column report_helpfulness drop not null,
    alter column review_usage_consent drop not null,
    add column if not exists survey_schema varchar(32),
    add column if not exists child_enjoyment varchar(100);
