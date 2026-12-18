-- 관리자 화면에서 회원에게 메일 보내기(12-18 운영 요청, Sprint 3 관리 M01-3 이메일 소통 전략).
-- 가입 안내 메일은 틀을 저장해 두고 가입할 때마다 자동으로 보낸다. 홍보·안내 메일은 그때그때 써서 한 번에 보낸다.
-- 받는 주소는 어디에도 저장하지 않는다. 보낸 기록에는 제목·본문·받은 사람 수만 남긴다.

-- 자동 메일 틀. 지금은 WELCOME(가입 안내) 하나. enabled가 꺼져 있으면 보내지 않는다.
-- 이미지는 메일 본문 위에 들어가는 한 장. 크기가 작아(2MB 이하) 저장소 대신 이 행에 둔다.
create table if not exists public.mail_template (
    template_key text primary key,
    subject text not null,
    body text not null,
    image bytea,
    image_type text,
    enabled boolean not null default false,
    updated_by uuid,
    updated_at timestamptz not null default now()
);

-- 한 번에 보낸 메일 기록. audience: MARKETING(마케팅 수신 동의 회원) 또는 ALL(전체 회원, 서비스 안내용).
create table if not exists public.mail_campaign (
    id uuid primary key default gen_random_uuid(),
    audience text not null check (audience in ('MARKETING', 'ALL')),
    subject text not null,
    body text not null,
    has_image boolean not null default false,
    recipient_count integer not null default 0,
    sent_count integer not null default 0,
    failed_count integer not null default 0,
    status text not null default 'SENDING' check (status in ('SENDING', 'DONE')),
    created_by uuid,
    created_at timestamptz not null default now(),
    finished_at timestamptz
);

create index if not exists mail_campaign_created_at_idx on public.mail_campaign (created_at desc);

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.mail_template, public.mail_campaign from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.mail_template, public.mail_campaign from authenticated';
    end if;
end $$;
