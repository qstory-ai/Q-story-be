-- QA 주소(qa.qstory.ai.kr·admin.qstory.ai.kr)에서 쓴 계정을 그라파나 실제 이용자(BETA) 통계에서 뺀다(12-23 요청).
-- 세션·이벤트·GA 통계는 이미 빠진다. 앱이 QA 주소에서 보내는 이벤트는 traffic_type=qa이고(FE traffic-type.ts)
-- 182 session_traffic이 그 세션을 끝까지 QA로 본다. GA 뷰도 주소로 QA를 가른다(137).
-- 그런데 가입·로그인·체험 신청서 수는 계정 이름이 테스트처럼 보이는지(looks_like_test)만 봤다.
-- 그래서 QA 주소에서 평범한 이름으로 만든 계정은 BETA 가입·로그인으로 셌다.
--
-- 팀 내부 계정(grafana.internal_accounts)을 아래 중 하나에 걸리는 계정으로 둔다.
--   - QA·STAFF 역할이거나 QA 테스트 계정 표시(qa_test_account)가 있다
--   - 가입 직후 남긴 통계 세션(user_acquisition.beta_session_id)이 QA·DEV 세션이다
--   - 그 계정에 이어진 통계 세션 중 하나라도 QA·DEV로 기록됐거나 qa·dev 이벤트를 보냈다
-- 그리고 가입(signups, signup_channels)·로그인(logins)·체험 신청서(trial_signups)·전체 응답(user_responses)의 is_test에 더한다.
-- 체험 신청서는 체험 세션이 QA 세션이거나 체험을 가져간 계정이 내부 계정일 때도 뺀다.
-- 표시 없이 공개 주소에서만 쓴 팀원 계정은 여기서도 못 뺀다(IP를 저장하지 않는다).
-- 함수 대신 뷰로 둔다. 뷰 안에서 부른 SQL 함수는 조회한 역할(grafana_reader) 권한으로 테이블을 읽어 막히기 때문이다.
-- 칸 이름·순서·타입은 원래 뷰 그대로다. 데이터는 바꾸지 않는다.

create or replace view grafana.internal_accounts as
select u.id as user_id
from public.app_user u
where u.role in ('QA', 'STAFF')
   or coalesce(u.qa_test_account, false)
   or exists (select 1 from public.user_acquisition a
              join grafana.session_traffic st on st.session_id = a.beta_session_id
              where a.user_id = u.id and st.traffic_type in ('QA', 'DEV'))
   or exists (select 1 from public.story_sessions s
              where s.user_id = u.id
                and (s.traffic_type in ('QA', 'DEV')
                     or exists (select 1 from public.story_events e
                                where e.session_id = s.id and e.metadata ->> 'traffic_type' in ('qa', 'dev'))));

create or replace view grafana.signups as
select
    created_at,
    case role when 'PARENT' then '보호자' when 'TUTOR' then '선생님' when 'DIRECTOR' then '원장' else role end as role,
    deleted_at is not null as deleted,
    role not in ('PARENT', 'TUTOR', 'DIRECTOR')
        or grafana.looks_like_test(array[login_id, display_name, child_name], email)
        or exists (select 1 from grafana.internal_accounts ia where ia.user_id = app_user.id) as is_test
from public.app_user;

create or replace view grafana.logins as
select
    l.created_at,
    l.login_day,
    md5(l.user_id::text) as user_key,
    case l.role when 'PARENT' then '보호자' when 'TUTOR' then '선생님' when 'DIRECTOR' then '원장' else l.role end as role,
    case l.method when 'PASSWORD' then '아이디·비밀번호' when 'GOOGLE' then '구글' when 'KAKAO' then '카카오' when 'REFRESH' then '로그인 유지' else l.method end as method,
    l.method <> 'REFRESH' and l.created_at - u.created_at < interval '1 minute' as is_signup,
    l.role not in ('PARENT', 'TUTOR', 'DIRECTOR')
        or grafana.looks_like_test(array[u.login_id, u.display_name, u.child_name], u.email)
        or exists (select 1 from grafana.internal_accounts ia where ia.user_id = l.user_id) as is_test
from public.auth_login_log l
join public.app_user u on u.id = l.user_id;

create or replace view grafana.signup_channels as
select
    u.created_at,
    u.role,
    grafana.looks_like_test(array[u.login_id, u.display_name, u.child_name], coalesce(u.email, u.login_id))
        or coalesce(u.qa_test_account, false)
        or exists (select 1 from grafana.internal_accounts ia where ia.user_id = u.id) as is_test,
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
    grafana.looks_like_test(array[r.parent_name, r.discovery_source], r.email)
        -- 184: QA 주소에서 연 체험이거나, 체험을 가져간 계정이 팀 내부 계정이면 뺀다.
        or exists (select 1 from public.trial_session t join grafana.session_traffic st on st.session_id = t.beta_session_id
                   where t.id = r.trial_id and st.traffic_type in ('QA', 'DEV'))
        or (lu.id is not null and exists (select 1 from grafana.internal_accounts ia where ia.user_id = lu.id)) as is_test,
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

create or replace view grafana.user_responses as
select created_at as occurred_at, '출시 알림 신청'::text as kind,
       concat_ws(' · ', nullif(child_age, ''), nullif(discovery_source, '')) as summary, parent_name as name, email, phone, case when wants_contact then '동의' else '미동의' end as contact_consent,
       grafana.looks_like_test(array[parent_name, child_age, discovery_source], email) or child_age !~ '[0-9]'
           or length(trim(coalesce(discovery_source, ''))) < 2 or discovery_source ~ '^[0-9 .x]+$'
           or exists (select 1 from public.trial_session t join grafana.session_traffic st on st.session_id = t.beta_session_id
                   where t.id = launch_notification_requests.trial_id and st.traffic_type in ('QA', 'DEV')) as is_test
from public.launch_notification_requests
union all
select created_at, '가입',
       case role when 'PARENT' then '보호자' when 'TUTOR' then '선생님' when 'DIRECTOR' then '원장' else role end, display_name, email, null, null,
       grafana.looks_like_test(array[login_id, display_name, child_name], email) or exists (select 1 from grafana.internal_accounts ia where ia.user_id = app_user.id)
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

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.internal_accounts, grafana.signups, grafana.logins, grafana.signup_channels, grafana.trial_signups, grafana.user_responses from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.internal_accounts, grafana.signups, grafana.logins, grafana.signup_channels, grafana.trial_signups, grafana.user_responses from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.internal_accounts, grafana.signups, grafana.logins, grafana.signup_channels, grafana.trial_signups, grafana.user_responses to grafana_reader';
    end if;
end
$$;
