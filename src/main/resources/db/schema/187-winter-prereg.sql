-- 겨울방학 그림책 모험대 1기 사전신청(2026-12-28 00:00 ~ 2027-01-03 23:59 KST). 지금은 0원이고 1월 4일에 구매가 열린다.
-- 신청한 이메일에 사전신청 할인가(기본형 19,900원, 프리미엄 49,900원)가 묶인다.
-- 로그인한 보호자는 계정 이메일로, 비회원은 이메일 인증 코드를 거쳐 신청한다. 비회원이 나중에 같은 이메일로 가입하면
-- GET /v1/winter-prereg/me가 user_id를 채운다. 전화번호, 아이 정보, 주소는 받지 않는다.
-- 이메일은 소문자로 저장한다. 한 행사에 같은 이메일은 취소하지 않은 신청이 하나만 있다. 취소한 뒤 다시 신청하면 새 행이 생긴다.
create table if not exists public.winter_prereg (
    id uuid primary key,
    event_code text not null,
    email varchar(320) not null,
    user_id uuid references public.app_user(id) on delete set null,
    product text check (product in ('BASIC', 'PREMIUM', 'UNDECIDED')),
    privacy_agreed_at timestamptz not null,
    purchase_mail_opt_in boolean not null,
    purchase_mail_opt_in_at timestamptz,
    entry_from text,
    utm_source text,
    created_at timestamptz not null default now(),
    canceled_at timestamptz,
    confirmation_sent_at timestamptz
);

create unique index if not exists winter_prereg_active_email_uidx
    on public.winter_prereg (event_code, email) where canceled_at is null;
create index if not exists winter_prereg_user_idx
    on public.winter_prereg (user_id) where user_id is not null;

-- 앱 서버(DB 소유자)만 읽고 쓴다. Supabase의 anon·authenticated 역할로는 볼 수 없다.
alter table public.winter_prereg enable row level security;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.winter_prereg from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.winter_prereg from authenticated';
    end if;
end
$$;
