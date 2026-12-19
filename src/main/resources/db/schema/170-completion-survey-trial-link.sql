-- 1분 후기를 체험과 회원에 잇는다(12-19 운영 요청).
-- 팀은 후기에서 이름을 받자고 했지만 이름은 동명이인이 있고 후기 문항이 하나 늘어난다. 대신 후기를 낸 체험 번호를 저장한다.
-- 후기는 체험 화면에서 뜨므로 앱이 체험 번호와 토큰을 같이 보낸다. 토큰이 맞을 때만 저장한다(TrialSessionService.linkSurvey).
-- 그 보호자가 가입하며 체험을 가져가면(trial_session.user_id) 후기도 그 계정과 이어진다. 회원 번호를 후기에 따로 저장하지 않으니
-- 탈퇴하면 연결도 같이 사라진다. 체험 기록이 지워지면 trial_id는 비운다.
alter table public.completion_surveys
    add column if not exists trial_id uuid references public.trial_session(id) on delete set null;
create index if not exists completion_surveys_trial_id_idx on public.completion_surveys (trial_id) where trial_id is not null;

-- 164 뷰 뒤에 체험 여부와 연결된 계정 칸을 붙인다(create or replace view는 칸을 뒤에만 더할 수 있다).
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
    u.created_at as signed_up_at
from public.completion_surveys s
left join public.trial_session t on t.id = s.trial_id
left join public.app_user u on u.id = t.user_id and u.deleted_at is null;

-- 169 뷰 뒤에 같은 체험의 1분 후기 수를 붙인다.
create or replace view grafana.trial_signups as
select
    r.created_at,
    r.parent_name,
    r.email,
    r.phone,
    r.child_age,
    r.discovery_source,
    r.wants_contact,
    r.trial_id is not null as tried_demo,
    case
        when tu.id is not null then '같은 기기 체험'
        when eu.id is not null and eu.email_verified_at is not null then '인증된 이메일'
        when eu.id is not null then '이메일만 같음(미인증)'
        when nm.n > 0 then '이름만 같음(확인 필요)'
        else '-'
    end as link,
    coalesce(tu.id, case when eu.email_verified_at is not null then eu.id end) as user_id,
    lu.display_name as account_name,
    coalesce(nullif(lu.email, ''), case when lu.login_id like '%@%' then lu.login_id end) as account_email,
    lu.created_at as signed_up_at,
    coalesce(nm.n, 0) as same_name_parents,
    (select count(*) from public.parent_child pc where pc.parent_id = lu.id) as children,
    (select count(*) from public.story_completion sc where sc.user_id = lu.id) as completions,
    (select max(sc.completed_at) from public.story_completion sc where sc.user_id = lu.id) as last_completed_at,
    grafana.looks_like_test(array[r.parent_name, r.discovery_source], r.email) as is_test,
    -- 170: 같은 체험에서 낸 1분 후기 수. 가입하지 않았어도 신청서와 후기가 같은 사람인지 알 수 있다.
    (select count(*) from public.completion_surveys cs where cs.trial_id = r.trial_id) as surveys
from public.launch_notification_requests r
-- 1) 같은 기기 체험. 탈퇴 계정은 뺀다.
left join lateral (
    select u.id
    from public.trial_session t
    join public.app_user u on u.id = t.user_id and u.deleted_at is null
    where t.id = r.trial_id
) tu on true
-- 2) 같은 이메일의 보호자 계정. 9월 초 이전 계정은 아이디가 이메일이다. 여러 개면 인증한 계정, 먼저 가입한 계정 순.
left join lateral (
    select u.id, u.email_verified_at
    from public.app_user u
    where r.email is not null
      and u.role = 'PARENT' and u.deleted_at is null
      and lower(coalesce(nullif(u.email, ''), u.login_id)) = lower(trim(r.email))
    order by u.email_verified_at is null, u.created_at
    limit 1
) eu on tu.id is null
-- 연결된 계정 정보. 미인증 이메일이나 이름만 같은 경우는 잇지 않으니 비운다.
left join public.app_user lu
    on lu.id = coalesce(tu.id, case when eu.email_verified_at is not null then eu.id end)
-- 이름이 같은 보호자 수(공백 무시). 연결 근거로 쓰지 않고 확인용 숫자로만 둔다.
left join lateral (
    select count(*) as n
    from public.app_user u
    where u.role = 'PARENT' and u.deleted_at is null
      and replace(u.display_name, ' ', '') = replace(r.parent_name, ' ', '')
) nm on true;

-- 권한은 164, 169에서 준 그대로지만 뷰를 다시 만들었으니 한 번 더 확인한다.
do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.survey_contacts, grafana.trial_signups from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.survey_contacts, grafana.trial_signups from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.survey_contacts, grafana.trial_signups to grafana_reader';
    end if;
end
$$;
