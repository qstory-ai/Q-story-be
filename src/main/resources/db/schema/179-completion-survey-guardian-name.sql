-- 1분 후기 첫머리에서 보호자 성함과 아이 연령을 두 갈래 모두 받는다(12-22 지명 요청, 피그마 2921:2418).
-- 178은 전화 인터뷰를 신청한 경우에만 성함을 받아 interview_participation = 'YES'일 때만 칸을 채우게 막았다.
-- 이제 인터뷰를 신청하지 않아도 성함이 들어오니 그 제약을 뗀다. 칸 이름과 뷰는 그대로 쓴다.
-- 보호자만 둘러본 경우의 child_age_band도 이제 채워진다. 이 칸에는 원래 갈래 제약이 없다.
alter table public.completion_surveys drop constraint if exists completion_survey_interview_name_check;

comment on column public.completion_surveys.interview_name is
    '1분 후기에서 받은 보호자 성함. 12-22부터 인터뷰 신청과 상관없이 받는다. 계정 연결에는 쓰지 않는다.';
