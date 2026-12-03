-- 운영 QA 주소(qa.qstory.ai.kr)와 QA 통계 제외(2026-12-03).
-- 1) QA 저장소 테이블. develop은 131에서 이미 만들었고, 운영(main)에는 131이 없어 여기서 만든다.
--    if not exists라 개발 DB에서는 아무것도 바뀌지 않는다. 131과 정의가 같다.
create table if not exists public.qa_check (
    path text primary key,
    screen jsonb not null,
    status text not null check (status in ('UNREVIEWED', 'ISSUE', 'RETEST', 'PASSED')),
    version integer not null default 1,
    updated_by uuid not null references public.app_user(id),
    updated_at timestamptz not null default now(),
    release text not null default ''
);
create table if not exists public.qa_issue (
    id uuid primary key,
    path text not null references public.qa_check(path),
    screen jsonb not null,
    description text not null,
    transcript jsonb not null default '[]',
    release text not null default '',
    status text not null check (status in ('ISSUE', 'RETEST', 'PASSED')),
    version integer not null default 1,
    reporter_id uuid not null references public.app_user(id),
    updated_by uuid not null references public.app_user(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index if not exists qa_issue_created_idx on public.qa_issue(created_at desc, id);
create index if not exists qa_issue_path_idx on public.qa_issue(path, status);
create table if not exists public.qa_screen (
    user_id uuid not null references public.app_user(id),
    path text not null,
    screen jsonb not null,
    favorite boolean not null default false,
    visited_at timestamptz,
    primary key (user_id, path)
);
create index if not exists qa_screen_recent_idx on public.qa_screen(user_id, visited_at desc);
-- Never expose internal findings through a public Supabase table endpoint.
alter table public.qa_check enable row level security;
alter table public.qa_issue enable row level security;
alter table public.qa_screen enable row level security;

-- 2) 1분 후기가 어디서 왔는지. 앱이 QA 주소나 QA·STAFF 계정에서 보낸 후기는 QA로 적는다.
alter table public.completion_surveys
    add column if not exists traffic_type text not null default 'BETA'
        check (traffic_type in ('UNKNOWN', 'BETA', 'QA', 'DEV'));

-- 3) GA 주소 구분. QA 주소(qa·admin)는 QA, 개발 앱(dev)은 DEV로 본다. 나머지는 096과 같다(권한도 그대로).
create or replace view grafana.ga_daily_events as
select
    m.property_id,
    m.metric_date,
    case
        when m.host_name in ('localhost', '127.0.0.1') or m.host_name like '192.168.%' or m.host_name like '10.%' then 'DEV'
        when m.host_name = 'dev.qstory.ai.kr' then 'DEV'
        when m.host_name like '%.vercel.app' or m.host_name in ('qa.qstory.ai.kr', 'admin.qstory.ai.kr') then 'QA'
        else 'BETA'
    end as traffic_type,
    case
        when m.host_name in ('qstory.ai.kr', 'www.qstory.ai.kr', 'start.qstory.ai.kr') then '랜딩'
        when m.host_name in ('demo.qstory.ai.kr', 'app.qstory.ai.kr', 'play.qstory.ai.kr') or m.qs_surface = 'app' then '앱'
        else '기타'
    end as surface,
    case
        when m.session_source = 'qr' or m.session_medium = 'offline' then 'QR'
        when m.session_source = '(direct)' then '직접'
        when m.session_medium = 'organic' then '검색'
        when m.session_medium in ('cpc', 'ppc', 'paid', 'paidsearch', 'display') then '광고'
        when m.session_medium = 'social' or m.session_source ~* '(instagram|facebook|kakao|band|threads|twitter|youtube|blog\.naver)' then 'SNS'
        when m.session_medium = 'email' then '이메일'
        when m.session_medium = 'referral' then '다른 사이트'
        when m.session_source in ('history', 'live', 'home_card', 'story_end', 'notification', 'list') and m.session_medium = '(not set)' then '앱 안 이동'
        when m.session_source = '(not set)' then '알 수 없음'
        else '기타'
    end as channel,
    m.host_name,
    m.session_source,
    m.session_medium,
    m.session_campaign,
    m.qs_platform,
    m.qs_surface,
    m.event_name,
    m.event_count,
    m.total_users,
    m.sessions
from public.ga_daily_metrics m;

create or replace view grafana.ga_daily_traffic as
select
    t.property_id,
    t.metric_date,
    case
        when t.host_name in ('localhost', '127.0.0.1') or t.host_name like '192.168.%' or t.host_name like '10.%' then 'DEV'
        when t.host_name = 'dev.qstory.ai.kr' then 'DEV'
        when t.host_name like '%.vercel.app' or t.host_name in ('qa.qstory.ai.kr', 'admin.qstory.ai.kr') then 'QA'
        else 'BETA'
    end as traffic_type,
    case
        when t.host_name in ('qstory.ai.kr', 'www.qstory.ai.kr', 'start.qstory.ai.kr') then '랜딩'
        when t.host_name in ('demo.qstory.ai.kr', 'app.qstory.ai.kr', 'play.qstory.ai.kr') or t.qs_surface = 'app' then '앱'
        else '기타'
    end as surface,
    case
        when t.session_source = 'qr' or t.session_medium = 'offline' then 'QR'
        when t.session_source = '(direct)' then '직접'
        when t.session_medium = 'organic' then '검색'
        when t.session_medium in ('cpc', 'ppc', 'paid', 'paidsearch', 'display') then '광고'
        when t.session_medium = 'social' or t.session_source ~* '(instagram|facebook|kakao|band|threads|twitter|youtube|blog\.naver)' then 'SNS'
        when t.session_medium = 'email' then '이메일'
        when t.session_medium = 'referral' then '다른 사이트'
        when t.session_source in ('history', 'live', 'home_card', 'story_end', 'notification', 'list') and t.session_medium = '(not set)' then '앱 안 이동'
        when t.session_source = '(not set)' then '알 수 없음'
        else '기타'
    end as channel,
    t.host_name,
    t.session_source,
    t.session_medium,
    t.session_campaign,
    t.qs_platform,
    t.qs_surface,
    t.total_users,
    t.new_users,
    t.sessions,
    t.engaged_sessions,
    t.page_views
from public.ga_daily_traffic t;

-- 4) 그라파나 응답 뷰. QA로 들어온 1분 후기와 QA·STAFF 계정의 마이페이지 요청을 테스트(is_test)로 표시한다. 나머지는 093과 같다.
create or replace view grafana.survey_answers as
select
    created_at, story_id, child_age_band, child_engagement, input_understanding, help_needed, child_reactions,
    disruptions, report_helpfulness, best_aspect, top_priority, retry_interest, one_line_review, review_usage_consent,
    wants_next_stories, contact, contact_consent,
    grafana.looks_like_test(array[one_line_review, top_priority, best_aspect], contact)
        or traffic_type in ('QA', 'DEV') as is_test
from public.completion_surveys;

create or replace view grafana.user_responses as
select created_at as occurred_at, '출시 알림 신청'::text as kind,
       concat_ws(' · ', nullif(child_age, ''), nullif(discovery_source, '')) as summary, parent_name as name, email, phone, case when wants_contact then '동의' else '미동의' end as contact_consent,
       grafana.looks_like_test(array[parent_name, child_age, discovery_source], email) or child_age !~ '[0-9]'
           or length(trim(coalesce(discovery_source, ''))) < 2 or discovery_source ~ '^[0-9 .x]+$' as is_test
from public.launch_notification_requests
union all
select created_at, '가입',
       case role when 'PARENT' then '보호자' when 'TUTOR' then '선생님' when 'DIRECTOR' then '원장' else role end, display_name, email, null, null,
       grafana.looks_like_test(array[login_id, display_name, child_name], email)
from public.app_user
where role in ('PARENT', 'TUTOR', 'DIRECTOR')
union all
select created_at, '1분 후기',
       concat_ws(' · ', nullif(child_age_band, ''), '몰입 ' || child_engagement, '리포트 ' || report_helpfulness,
                 left(regexp_replace(regexp_replace(coalesce(nullif(one_line_review, ''), nullif(top_priority, ''), ''),
                     '[[:alnum:]._%+-]+@[[:alnum:].-]+\.[[:alpha:]]+', '(이메일)', 'g'),
                     '01[0-9][- .]?[0-9]{3,4}[- .]?[0-9]{4}', '(전화번호)', 'g'), 120)), null,
       case when contact like '%@%' then contact end, case when contact not like '%@%' then nullif(contact, '') end, contact_consent,
       grafana.looks_like_test(array[one_line_review, top_priority, best_aspect], contact) or traffic_type in ('QA', 'DEV')
from public.completion_surveys
union all
select created_at, '협업 문의',
       concat_ws(' · ', nullif(affiliation, ''), nullif(role, ''),
                 left(regexp_replace(regexp_replace(coalesce(message, ''),
                     '[[:alnum:]._%+-]+@[[:alnum:].-]+\.[[:alpha:]]+', '(이메일)', 'g'),
                     '01[0-9][- .]?[0-9]{3,4}[- .]?[0-9]{4}', '(전화번호)', 'g'), 120)), name, email, phone, '문의(연락 요청)',
       grafana.looks_like_test(array[name, affiliation, message], email)
from public.partnership_inquiries
union all
select f.created_at, case when f.message like '[오류 제보]%' then '오류 제보' else '기능 제안' end,
       left(regexp_replace(regexp_replace(f.message,
           '[[:alnum:]._%+-]+@[[:alnum:].-]+\.[[:alpha:]]+', '(이메일)', 'g'),
           '01[0-9][- .]?[0-9]{3,4}[- .]?[0-9]{4}', '(전화번호)', 'g'), 120),
       u.display_name, u.email, null, null,
       grafana.looks_like_test(array[u.login_id, u.display_name], u.email) or coalesce(u.role in ('QA', 'STAFF'), false)
from public.improvement_feedback f
left join public.app_user u on u.id = f.user_id
union all
select created_at, '회원 탈퇴', null, null, null, null, null, false
from public.account_deletion_feedback;
