-- 관리자 화면 기록 열람 "회원가입" 탭을 지금 가입 흐름이 받는 항목과 맞춘다(12-22 기획 요청).
-- 가입 폼은 아이디·이메일 또는 구글·카카오로 계정을 만들고, 보호자는 바로 이어서 아이 프로필(이름·출생 연도·월)을 등록한다.
-- 176 뷰 뒤에 두 칸을 붙인다(create or replace view는 칸을 뒤에만 더할 수 있다).
--   login_method: 아이디 / 구글 / 카카오
--   children: 보호자가 등록한 아이의 출생 연월(없으면 연령대). 아이 이름은 화면에 꺼내지 않는다.
-- 데이터는 바꾸지 않는다. 뷰만 다시 만든다.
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
    end as acquisition,
    -- 181
    case u.oauth_provider when 'GOOGLE' then '구글' when 'KAKAO' then '카카오' else '아이디' end as login_method,
    (select string_agg(
                case
                    when pc.birth_year is null then pc.age_band
                    when pc.birth_month is null then pc.birth_year || '년생'
                    else pc.birth_year || '년 ' || pc.birth_month || '월생'
                end, ', ' order by pc.created_at)
     from public.parent_child pc
     where pc.parent_id = u.id) as children
from public.app_user u
left join public.notification_settings ns on ns.user_id = u.id
left join public.user_acquisition a on a.user_id = u.id
where u.role in ('PARENT', 'TUTOR', 'DIRECTOR')
  and u.deleted_at is null;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on grafana.signup_contacts from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on grafana.signup_contacts from authenticated';
    end if;
    if exists (select 1 from pg_roles where rolname = 'grafana_reader') then
        execute 'grant select on grafana.signup_contacts to grafana_reader';
    end if;
end
$$;
