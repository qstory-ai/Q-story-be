-- 1분 후기 전화 인터뷰에 보호자 성함을 받는다(12-22 무료체험 검수).
-- 170에서는 동명이인 걱정과 문항 수 때문에 후기에서 이름을 받지 않기로 했다. 그 결정은 그대로 둔다.
-- 다만 인터뷰를 신청한 사람에게 전화하려면 부를 이름이 필요하다. 그래서 인터뷰 신청을 고른 경우에만 번호 칸 옆에서 받는다.
-- 후기와 계정 연결은 계속 trial_id로 한다. 이름은 연결에 쓰지 않는다.
alter table public.completion_surveys
    add column if not exists interview_name varchar(40);

alter table public.completion_surveys drop constraint if exists completion_survey_interview_name_check;
alter table public.completion_surveys add constraint completion_survey_interview_name_check
    check (interview_name is null or interview_participation = 'YES');

-- 170 뷰 뒤에 성함 칸을 붙인다(create or replace view는 칸을 뒤에만 더할 수 있다).
create or replace view grafana.survey_contacts as
select
    s.created_at,
    case s.experienced_by when 'CHILD' then '아이' when 'GUARDIAN_ONLY' then '보호자만' end as experienced_by,
    s.child_age_band,
    coalesce(s.child_enjoyment, s.child_engagement || '점') as enjoyment,
    s.help_needed,
    s.best_aspect,
    (select string_agg(d, ', ') from jsonb_array_elements_text(coalesce(s.disruptions, '[]'::jsonb)) d) as disruptions,
    s.top_priority,
    s.retry_interest,
    s.one_line_review,
    s.review_usage_consent,
    case s.interview_participation when 'YES' then '신청' when 'NO' then '안 함' when 'SKIPPED' then '건너뜀' end as interview,
    regexp_replace(coalesce(s.interview_phone, case when s.contact not like '%@%' then nullif(s.contact, '') end),
                   '^(010)([0-9]{4})([0-9]{4})$', '\1-\2-\3') as phone,
    case when s.contact like '%@%' then s.contact end as email,
    coalesce(s.interview_participation = 'YES', false)
        or (coalesce(s.contact, '') <> '' and coalesce(s.contact_consent, '') = '동의합니다') as can_contact,
    grafana.looks_like_test(array[s.one_line_review, s.top_priority, s.best_aspect], s.contact)
        or s.traffic_type in ('QA', 'DEV') as is_test,
    -- 170: 체험 화면에서 낸 후기를 그 체험을 가입하며 가져간 계정에 잇는다. 탈퇴 계정은 뺀다.
    s.trial_id is not null as from_trial,
    u.id as user_id,
    u.display_name as account_name,
    coalesce(nullif(u.email, ''), case when u.login_id like '%@%' then u.login_id end) as account_email,
    u.created_at as signed_up_at,
    -- 178: 전화 인터뷰를 신청하며 남긴 보호자 성함.
    s.interview_name
from public.completion_surveys s
left join public.trial_session t on t.id = s.trial_id
left join public.app_user u on u.id = t.user_id and u.deleted_at is null;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.survey_contacts from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.survey_contacts from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.survey_contacts to grafana_reader';
    end if;
end
$$;
