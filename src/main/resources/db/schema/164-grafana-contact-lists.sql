-- 그라파나 "사용자 응답" 대시보드 맨 위 "연락할 사람" 칸용 뷰 두 개(12-17 운영 요청).
-- 실제로 연락할 사람을 한 화면에서 보려고 가입자와 1분 후기를 따로 모았다. 1분 후기는 익명 제출이라 가입자와 이어지지 않는다.
-- 기존 grafana.user_responses는 가입의 마케팅 수신 여부와 1분 후기의 전화 인터뷰 신청(136)을 담지 않아서 새로 만든다.

-- 가입자 연락처. 탈퇴한 계정은 뺀다.
-- 이메일: 9월 초 이전 계정은 email 칸이 비어 있고 아이디가 이메일이라 아이디를 쓴다.
-- 마케팅 수신: 지금 설정(notification_settings)을 따르되 동의 기록(user_consent, 067)이 없으면 그대로 믿지 않는다.
--   031 때는 설정 기본값이 켜짐이라 동의 없이 켜진 계정이 있다. 그런 계정은 '확인 필요'로 둔다.
--   설정 행이 아예 없으면(067 이전 가입) '기록 없음'이다.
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
    grafana.looks_like_test(array[u.login_id, u.display_name, u.child_name], coalesce(u.email, u.login_id)) as is_test
from public.app_user u
left join public.notification_settings ns on ns.user_id = u.id
where u.role in ('PARENT', 'TUTOR', 'DIRECTOR')
  and u.deleted_at is null;

-- 1분 후기 답과 연락처. 지금 양식(SHORT_V1)은 전화 인터뷰 신청과 번호를, 예전 양식은 체험단 안내 연락처(contact)를 받았다.
-- can_contact: 인터뷰를 신청했거나, 예전 양식에서 연락처를 남기고 수집에 동의한 응답.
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
        or s.traffic_type in ('QA', 'DEV') as is_test
from public.completion_surveys s;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.signup_contacts, grafana.survey_contacts from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.signup_contacts, grafana.survey_contacts from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.signup_contacts, grafana.survey_contacts to grafana_reader';
    end if;
end
$$;
