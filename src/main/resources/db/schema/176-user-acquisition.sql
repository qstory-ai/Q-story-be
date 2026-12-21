-- 가입한 계정의 유입 경로(12-22, 노션 Q-120 "홍보 채널별 유입 추적").
-- 지금까지 utm은 익명 통계 세션(story_sessions)에만 남았다. 세션이 계정에 이어지는 건 로그인한 채로 통계 이벤트를 보낼 때뿐이라
-- 최근 30일 가입 23명 중 8명만 이어졌다. 그래서 가입 직후 앱이 직접 한 번 보내고(POST /v1/me/acquisition), 여기 남긴다.
-- 계정마다 한 줄. 처음 남긴 값을 바꾸지 않는다(첫 유입 기준).
-- utm이 하나도 없으면 직접 방문으로 본다. 이 표에 줄이 없는 계정은 이 기능 전에 가입한 계정이다.
create table if not exists public.user_acquisition (
    user_id uuid primary key references public.app_user(id) on delete cascade,
    beta_session_id uuid,
    utm_source text,
    utm_medium text,
    utm_campaign text,
    utm_content text,
    first_seen_at timestamptz,
    recorded_at timestamptz not null default now()
);

-- 이 기능 전에 가입한 계정 중 통계 세션이 이어진 계정은 그 세션의 utm으로 채운다(utm이 있는 가장 이른 세션).
insert into public.user_acquisition (user_id, beta_session_id, utm_source, utm_medium, utm_campaign, utm_content, first_seen_at, recorded_at)
select distinct on (s.user_id) s.user_id, s.id, s.utm_source, s.utm_medium, s.utm_campaign, s.utm_content,
       coalesce(s.first_landing_at, s.created_at), now()
from public.story_sessions s
join public.app_user u on u.id = s.user_id
where s.utm_source is not null
order by s.user_id, s.created_at
on conflict (user_id) do nothing;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.user_acquisition from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.user_acquisition from authenticated';
    end if;
end $$;

-- 관리자 화면 기록 열람 "가입자" 탭에 유입 칸을 붙인다. 뷰 열은 끝에만 더할 수 있어 맨 뒤에 둔다.
-- '(기록 전 가입)': 이 표가 생기기 전에 가입해 남은 값이 없는 계정. '직접': 남겼는데 utm이 없던 계정.
create or replace view grafana.signup_contacts as
select
    u.created_at,
    case u.role when 'PARENT' then '보호자' when 'TUTOR' then '선생님' when 'DIRECTOR' then '원장' else u.role end as role,
    u.display_name as name,
    coalesce(nullif(u.email, ''), case when u.login_id like '%@%' then u.login_id end) as email,
    u.email_verified_at is not null as email_verified,
    case
        when ns.user_id is null then '기록 없음'
        when not ns.marketing_enabled then '미동의'
        when exists (select 1 from public.user_consent c where c.user_id = u.id and c.consent_type = 'MARKETING') then '동의'
        else '확인 필요'
    end as marketing,
    regexp_replace(u.work_phone, '^(02|0[0-9]{2})([0-9]{3,4})([0-9]{4})$', '\1-\2-\3') as work_phone,
    grafana.looks_like_test(array[u.login_id, u.display_name, u.child_name], coalesce(u.email, u.login_id)) as is_test,
    case
        when a.user_id is null then '(기록 전 가입)'
        when a.utm_source is null then '직접'
        else concat_ws(' / ', a.utm_source, a.utm_medium, a.utm_campaign, a.utm_content)
    end as acquisition
from public.app_user u
left join public.notification_settings ns on ns.user_id = u.id
left join public.user_acquisition a on a.user_id = u.id
where u.role in ('PARENT', 'TUTOR', 'DIRECTOR')
  and u.deleted_at is null;

-- 그라파나 "유입 → 전환" 대시보드의 가입 이후 전환용. 개인정보 없이 계정 하나에 한 줄.
-- completed_stories: 끝까지 읽은 동화 수(story_completion). paid_orders/paid_amount: 결제 완료(PAID) 주문.
create or replace view grafana.signup_channels as
select
    u.created_at,
    u.role,
    grafana.looks_like_test(array[u.login_id, u.display_name, u.child_name], coalesce(u.email, u.login_id))
        or coalesce(u.qa_test_account, false) as is_test,
    a.user_id is not null as recorded,
    coalesce(a.utm_source, case when a.user_id is null then '(기록 전 가입)' else '(직접)' end) as utm_source,
    coalesce(a.utm_medium, '-') as utm_medium,
    coalesce(a.utm_campaign, '-') as utm_campaign,
    coalesce(a.utm_content, '-') as utm_content,
    (select count(distinct c.story_id) from public.story_completion c where c.user_id = u.id) as completed_stories,
    (select count(*) from public.payment_order p where p.user_id = u.id and p.status = 'PAID') as paid_orders,
    (select coalesce(sum(p.amount), 0) from public.payment_order p where p.user_id = u.id and p.status = 'PAID') as paid_amount
from public.app_user u
left join public.user_acquisition a on a.user_id = u.id
where u.role in ('PARENT', 'TUTOR', 'DIRECTOR')
  and u.deleted_at is null;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.signup_contacts, grafana.signup_channels from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.signup_contacts, grafana.signup_channels from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.signup_contacts, grafana.signup_channels to grafana_reader';
    end if;
end
$$;
