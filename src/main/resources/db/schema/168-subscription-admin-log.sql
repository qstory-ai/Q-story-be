-- 관리자 화면에서 이용권을 직접 주기·연장·끝내기(12-19 운영 요청). 결제 없이 바뀐 이용권은 전부 여기 한 줄씩 남긴다.
-- target_type: PERSONAL(app_user 개인 이용권) 또는 ORGANIZATION(organization 기관 이용권). target_id는 그 행의 id.
-- 바꾸기 전과 후의 상태·만료 시각·인원을 같이 남겨 나중에 무엇을 왜 바꿨는지 되짚을 수 있게 한다.
create table if not exists public.subscription_admin_log (
    id uuid primary key default gen_random_uuid(),
    target_type text not null check (target_type in ('PERSONAL', 'ORGANIZATION')),
    target_id uuid not null,
    action text not null check (action in ('GRANT', 'EXTEND', 'TERMINATE')),
    days integer,
    before_status text not null,
    before_expires_at timestamptz,
    before_seats integer,
    after_status text not null,
    after_expires_at timestamptz,
    after_seats integer,
    reason text not null,
    actor_id uuid not null,
    created_at timestamptz not null default now()
);

create index if not exists subscription_admin_log_created_at_idx on public.subscription_admin_log (created_at desc);
create index if not exists subscription_admin_log_target_idx on public.subscription_admin_log (target_type, target_id, created_at desc);

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.subscription_admin_log from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.subscription_admin_log from authenticated';
    end if;
end $$;
