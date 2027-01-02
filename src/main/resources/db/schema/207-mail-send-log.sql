-- 207: 메일 한 통마다 누구에게 어떤 메일이 갔는지 남긴다.
-- 받는 주소는 저장하지 않는다. 보낼 때 주소로 계정(app_user)과 겨울 사전신청(winter_prereg)을 찾아 그 id만 남긴다.
-- 둘 다 없으면(팀 주소로 보낸 시험 메일 등) 받는 사람 칸은 비어 있다.
-- 계정이나 신청이 지워지면 id도 비운다. 행은 1년 뒤 지운다(MailSendLog.deleteExpired).
create table if not exists public.mail_send_log (
    id bigserial primary key,
    user_id uuid references public.app_user(id) on delete set null,
    prereg_id uuid references public.winter_prereg(id) on delete set null,
    subject text not null,
    status text not null check (status in ('SENT', 'FAILED')),
    error text,
    sent_at timestamptz not null default now()
);

create index if not exists mail_send_log_user_idx on public.mail_send_log (user_id, sent_at desc) where user_id is not null;
create index if not exists mail_send_log_prereg_idx on public.mail_send_log (prereg_id, sent_at desc) where prereg_id is not null;
create index if not exists mail_send_log_sent_at_idx on public.mail_send_log (sent_at desc);

-- 앱 서버(DB 소유자)만 읽고 쓴다.
alter table public.mail_send_log enable row level security;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.mail_send_log from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.mail_send_log from authenticated';
    end if;
end
$$;
