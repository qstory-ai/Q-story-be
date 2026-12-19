-- 그라파나 "사용자 응답" 대시보드에 "체험 신청자 → 가입" 표를 넣기 위한 뷰(12-19 운영 요청).
-- 무료 체험 전에 남긴 신청서(launch_notification_requests)가 나중에 가입한 어느 계정인지 운영에서 찾아보려는 것이다.
-- 신청서에는 계정 칸이 없다. 그래서 저장하지 않고 조회할 때 두 가지 근거로만 잇는다.
--   1) 같은 기기 체험: 신청서의 trial_id(134) 체험을 그 계정이 가입하며 가져갔다(trial_session.user_id).
--   2) 인증된 이메일: 신청서 이메일과 같은 이메일을 인증한 계정(158)이 있다.
-- 이름은 동명이인이 흔해서(운영 보호자 33명 중 4명이 이름이 겹친다) 잇지 않는다. 같은 이름의 보호자 수만 보여 주고
-- 사람이 확인하게 둔다. 인증하지 않은 이메일이 같은 경우도 후보로만 표시한다.
-- 저장하지 않으니 탈퇴하면(deleted_at) 바로 연결이 사라지고, 신청서 쪽 개인정보 처리 방식도 그대로다.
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
    grafana.looks_like_test(array[r.parent_name, r.discovery_source], r.email) as is_test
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

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.trial_signups from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.trial_signups from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.trial_signups to grafana_reader';
    end if;
end
$$;
