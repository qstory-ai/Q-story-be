-- 그라파나 성장 대시보드 정리(12-22, 기획 요청).
-- 1) 팀 내부 체험을 실제 이용자(BETA) 통계에서 뺀다.
--    story_sessions.traffic_type은 이벤트가 들어올 때마다 그 이벤트의 traffic_type으로 덮인다(BetaEventService).
--    그래서 팀원이 ?traffic_type=qa로 한 번 열어 QA가 된 세션도 다음 이벤트에서 다시 BETA로 돌아간다.
--    통계 뷰는 세션이 한 번이라도 아래에 걸리면 끝까지 내부(QA·DEV)로 본다.
--    - 그 세션 이벤트 중 하나라도 traffic_type이 qa·dev였다(팀원 브라우저에서 qa 표시로 연 적이 있다)
--    - 세션에 이어진 계정이 QA·STAFF 역할이거나 테스트 계정처럼 보인다(grafana.looks_like_test, 093)
--    - 그 세션으로 시작한 무료 체험을 위와 같은 계정이 가져갔다
--    IP는 어디에도 저장하지 않아서 쓰지 않는다. 표시 없는 팀원 익명 방문은 여기서도 못 뺀다.
-- 2) 비용 대시보드에서 완독 1편당 비용을 내려고 story_events 뷰 끝에 동화 버전과 음성 길이를 붙인다.
-- 3) 1분 후기 지금 문항(SHORT_V1, 12-12)을 볼 수 있게 survey_answers 뷰 끝에 칸을 붙인다. 보호자 성함은 넣지 않는다.
-- create or replace view는 칸을 뒤에만 더할 수 있고 칸 타입을 못 바꾼다. traffic_type은 원래 타입(varchar(255))으로 맞춘다.

create or replace view grafana.session_traffic as
select
    s.id as session_id,
    (case
        when s.traffic_type in ('QA', 'DEV') then s.traffic_type
        when exists (select 1 from public.story_events e
                     where e.session_id = s.id and e.metadata ->> 'traffic_type' = 'dev') then 'DEV'
        when exists (select 1 from public.story_events e
                     where e.session_id = s.id and e.metadata ->> 'traffic_type' = 'qa') then 'QA'
        when exists (select 1 from public.app_user u
                     where u.id = s.user_id
                       and (u.role in ('QA', 'STAFF')
                            or grafana.looks_like_test(array[u.login_id, u.display_name, u.child_name], u.email))) then 'QA'
        when exists (select 1 from public.trial_session t
                     join public.app_user u on u.id = t.user_id
                     where t.beta_session_id = s.id
                       and (u.role in ('QA', 'STAFF')
                            or grafana.looks_like_test(array[u.login_id, u.display_name, u.child_name], u.email))) then 'QA'
        else s.traffic_type
    end)::varchar(255) as traffic_type,
    s.traffic_type as recorded_traffic_type
from public.story_sessions s;

create or replace view grafana.funnel_events as
select
    e.occurred_at,
    e.event_name,
    e.source,
    e.session_id,
    st.traffic_type,
    s.entry_source,
    s.utm_source,
    s.utm_medium,
    s.utm_campaign,
    e.metadata ->> 'turn_kind' as turn_kind
from public.story_events e
join public.story_sessions s on s.id = e.session_id
join grafana.session_traffic st on st.session_id = e.session_id
where e.event_name in (
    'LANDING_VIEW', 'LANDING_CTA_CLICK', 'STORY_STARTED', 'DIALOGUE_STEP', 'QUESTION_STARTED',
    'STORY_COMPLETED', 'PARENT_REPORT_OPENED', 'REPORT_VIEWED', 'APP_ENTRY', 'SIGNUP_COMPLETED');

create or replace view grafana.story_events as
select
    e.occurred_at,
    e.event_name,
    e.session_id,
    s.story_id,
    st.traffic_type,
    e.metadata ->> 'anchor_id' as anchor_id,
    e.metadata ->> 'scene_id' as scene_id,
    e.metadata ->> 'route' as route,
    e.metadata ->> 'result' as result,
    e.metadata ->> 'fail_reason' as fail_reason,
    e.metadata ->> 'issue_type' as issue_type,
    e.metadata ->> 'reason_code' as reason_code,
    e.metadata ->> 'action' as action,
    -- 182: 완독 1편을 (세션, 동화 버전, 날짜)로 세고 큐돌이 음성 길이를 세션별로 더하려고 붙인다.
    e.metadata ->> 'story_version' as story_version,
    e.metadata ->> 'turn_kind' as turn_kind,
    case when e.metadata ->> 'audio_ms' ~ '^[0-9]+$' then (e.metadata ->> 'audio_ms')::bigint end as audio_ms
from public.story_events e
join public.story_sessions s on s.id = e.session_id
join grafana.session_traffic st on st.session_id = e.session_id;

create or replace view grafana.survey_answers as
select
    s.created_at, s.story_id, s.child_age_band, s.child_engagement, s.input_understanding, s.help_needed, s.child_reactions,
    s.disruptions, s.report_helpfulness, s.best_aspect, s.top_priority, s.retry_interest, s.one_line_review, s.review_usage_consent,
    s.wants_next_stories, s.contact, s.contact_consent,
    grafana.looks_like_test(array[s.one_line_review, s.top_priority, s.best_aspect], s.contact)
        or s.traffic_type in ('QA', 'DEV')
        -- 182: 체험이 팀 내부 세션에서 시작했거나 테스트 계정이 가져간 후기도 뺀다.
        or exists (select 1 from public.trial_session t
                   left join grafana.session_traffic st on st.session_id = t.beta_session_id
                   left join public.app_user u on u.id = t.user_id
                   where t.id = s.trial_id
                     and (st.traffic_type in ('QA', 'DEV')
                          or u.role in ('QA', 'STAFF')
                          or grafana.looks_like_test(array[u.login_id, u.display_name, u.child_name], u.email))) as is_test,
    -- 182: 지금 문항(SHORT_V1). experienced_by = CHILD(아이와 함께) / GUARDIAN_ONLY(혼자 둘러봄).
    s.survey_schema,
    s.experienced_by,
    s.child_enjoyment,
    s.interview_participation
from public.completion_surveys s;

-- 180(겨울 사전신청 유입 경로) 뷰도 같은 기준으로 맞춘다. 칸 순서·타입은 180 그대로다.
create or replace view grafana.winter_prereg_entries as
select
    e.occurred_at,
    e.event_name,
    e.source,
    e.session_id,
    s.user_id,
    st.traffic_type,
    coalesce(
        nullif(e.metadata ->> 'entry_from', ''),
        case when coalesce(e.metadata ->> 'utm_source', s.utm_source) is not null then 'utm' end,
        'direct') as entry_from,
    coalesce(e.metadata ->> 'utm_source', s.utm_source) as utm_source,
    coalesce(e.metadata ->> 'utm_medium', s.utm_medium) as utm_medium,
    coalesce(e.metadata ->> 'utm_campaign', s.utm_campaign) as utm_campaign
from public.story_events e
join public.story_sessions s on s.id = e.session_id
join grafana.session_traffic st on st.session_id = e.session_id
where e.event_name in ('WINTER_PREREG_VIEW', 'WINTER_PREREG_SUBMITTED');

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.session_traffic, grafana.funnel_events, grafana.story_events, grafana.survey_answers, grafana.winter_prereg_entries from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.session_traffic, grafana.funnel_events, grafana.story_events, grafana.survey_answers, grafana.winter_prereg_entries from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.session_traffic, grafana.funnel_events, grafana.story_events, grafana.survey_answers, grafana.winter_prereg_entries to grafana_reader';
    end if;
end
$$;
