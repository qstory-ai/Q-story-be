-- 1분 후기에서 "보호자만 둘러봤어요"(experienced_by = GUARDIAN_ONLY)를 고르면 화면이 아이 관찰 문항을 묻지 않는다.
-- 그 후기는 몰입·이해·도움·반응·불편 칸이 비어 있으므로 not null을 푼다.
-- 아이가 했거나(CHILD) 값이 없는 예전 앱의 후기는 서비스(CompletionSurveyService)에서 여전히 모두 필수로 검사한다.
alter table public.completion_surveys
    alter column child_engagement drop not null,
    alter column input_understanding drop not null,
    alter column help_needed drop not null,
    alter column child_reactions drop not null,
    alter column disruptions drop not null;
