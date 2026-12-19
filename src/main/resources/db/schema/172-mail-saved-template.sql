-- 관리자 회원 메일 화면의 저장해 둔 메일 틀(12-19 운영 요청).
-- 자주 쓰는 홍보·안내 메일 문구를 이름 붙여 저장했다가 불러온다. 가입 안내 메일(mail_template)과는 따로다.
-- 이미지는 저장하지 않는다. 불러온 뒤 필요하면 다시 고른다.
create table if not exists public.mail_saved_template (
    id uuid primary key default gen_random_uuid(),
    name text not null,
    audience text not null check (audience in ('MARKETING', 'ALL')),
    subject text not null,
    body text not null,
    updated_by uuid,
    updated_at timestamptz not null default now()
);

create unique index if not exists mail_saved_template_name_idx on public.mail_saved_template (lower(name));

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.mail_saved_template from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.mail_saved_template from authenticated';
    end if;
end $$;
