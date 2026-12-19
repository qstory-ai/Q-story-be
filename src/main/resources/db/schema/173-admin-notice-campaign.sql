-- 관리자 화면에서 고객 계정에 앱 알림 보내기(12-19 운영 요청). 회원 메일과 같은 두 갈래로 보낸다.
-- MARKETING은 마케팅 수신을 켜고 동의 기록도 있는 계정, ALL은 고객 계정 전부(서비스 안내용)다.
-- 알림 한 건마다 notifications에 벨 알림이 남고(dedup_key = admin-notice:{id}) 기기가 등록된 계정은 푸시도 받는다.
-- 여기에는 보낸 내용과 사람 수만 남긴다. link는 정해진 목록의 키(HOME, LIBRARY 등)이고 실제 경로는 받는 사람 역할에 맞춰 서버가 고른다.
create table if not exists public.admin_notice_campaign (
    id uuid primary key default gen_random_uuid(),
    audience text not null check (audience in ('MARKETING', 'ALL')),
    title text not null,
    body text not null,
    link text not null,
    recipient_count integer not null default 0,
    push_target_count integer not null default 0,
    stored_count integer not null default 0,
    failed_count integer not null default 0,
    status text not null default 'SENDING' check (status in ('SENDING', 'DONE')),
    created_by uuid,
    created_at timestamptz not null default now(),
    finished_at timestamptz
);

create index if not exists admin_notice_campaign_created_at_idx on public.admin_notice_campaign (created_at desc);

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.admin_notice_campaign from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.admin_notice_campaign from authenticated';
    end if;
end $$;
