-- 관리자 화면에서 올린 메일 사진(12-19). 가입 안내 메일, 이벤트 블록, 홍보 메일 본문에 [사진:키]로 넣는다.
-- 보낼 때 메일 본문에 붙인다(cid:photo-키). 사진은 메일마다 다시 읽으므로 파일 자체를 여기 둔다(한 장 2MB까지).
-- key: 본문에 쓰는 짧은 이름(영문 소문자·숫자 8자). 지우는 기능은 없다. 이미 보낸 메일이나 저장한 문구가 가리킬 수 있어서다.
create table if not exists public.mail_image (
    id uuid primary key default gen_random_uuid(),
    key text not null,
    name text not null,
    content_type text not null,
    bytes bytea not null,
    size_bytes integer not null,
    width integer,
    height integer,
    created_by uuid,
    created_at timestamptz not null default now(),
    constraint mail_image_key_check check (key ~ '^[a-z0-9]{8}$')
);

create unique index if not exists mail_image_key_idx on public.mail_image (key);

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.mail_image from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.mail_image from authenticated';
    end if;
end $$;
