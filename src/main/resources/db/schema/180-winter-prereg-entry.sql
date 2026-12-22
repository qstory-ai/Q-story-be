-- 겨울방학 사전신청(12/28 오픈) 유입 경로. 사전신청 페이지를 본 것(WINTER_PREREG_VIEW)과 신청을 마친 것(WINTER_PREREG_SUBMITTED)을
-- 베타 이벤트로 받고, 어디서 들어왔는지(metadata.entry_from: email, home_banner, report, landing)를 함께 남긴다.
-- 가입 때 남기는 첫 유입(public.user_acquisition)은 그대로 둔다. 이 기록은 그와 별개로 사전신청 페이지에 들어온 경로다.

-- 1) 이벤트 이름 허용. 088의 목록에 둘을 더한다.
alter table public.story_events drop constraint if exists story_events_event_name_check;
alter table public.story_events add constraint story_events_event_name_check check (event_name in (
    'LANDING_VIEW','LANDING_CTA_CLICK','INTRO_CIRCLE_DRAG','STORY_STARTED','SCENE_REACHED','QUESTION_INVITE_SHOWN','QUESTION_SKIPPED',
    'QUESTION_STARTED','CHOICE_SELECTED','QUESTION_RESULT','PLAYBACK_ISSUE','EXPLICIT_EXIT','STORY_COMPLETED',
    'PARENT_REPORT_OPENED','SURVEY_OPENED','DIALOGUE_STEP',
    'APP_ENTRY','SIGNUP_STARTED','SIGNUP_COMPLETED','CHILD_REGISTERED','CLASS_JOIN','CONSENT_SAVED',
    'PLAYBACK_CONTROL','REPORT_VIEWED','REPORT_ACTION',
    'WINTER_PREREG_VIEW','WINTER_PREREG_SUBMITTED'));

-- 2) Grafana "사전신청 경로별 진입·신청" 표가 읽는 뷰.
--    entry_from이 없고 utm만 있으면 외부 홍보 링크로 보고 'utm', 둘 다 없으면 'direct'.
--    utm은 이벤트에 실린 값(그 페이지를 연 주소의 utm)을 먼저 보고, 없으면 세션의 마지막 utm을 쓴다.
create or replace view grafana.winter_prereg_entries as
select
    e.occurred_at,
    e.event_name,
    e.source,
    e.session_id,
    s.user_id,
    s.traffic_type,
    coalesce(
        nullif(e.metadata ->> 'entry_from', ''),
        case when coalesce(e.metadata ->> 'utm_source', s.utm_source) is not null then 'utm' end,
        'direct') as entry_from,
    coalesce(e.metadata ->> 'utm_source', s.utm_source) as utm_source,
    coalesce(e.metadata ->> 'utm_medium', s.utm_medium) as utm_medium,
    coalesce(e.metadata ->> 'utm_campaign', s.utm_campaign) as utm_campaign
from public.story_events e
join public.story_sessions s on s.id = e.session_id
where e.event_name in ('WINTER_PREREG_VIEW', 'WINTER_PREREG_SUBMITTED');

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.winter_prereg_entries from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.winter_prereg_entries from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.winter_prereg_entries to grafana_reader';
    end if;
end
$$;
