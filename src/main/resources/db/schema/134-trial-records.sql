-- A trial owns one reading session and four stable activity sessions. The secret is never stored in plaintext.
alter table public.activity_session drop constraint if exists activity_session_activity_check;
alter table public.activity_session add constraint activity_session_activity_check
    check (activity in ('PRE_READING', 'REPORTER', 'AUTHOR', 'ROBOT'));
alter table public.activity_session drop constraint if exists activity_session_status_check;
alter table public.activity_session add constraint activity_session_status_check
    check (status in ('NOT_STARTED', 'IN_PROGRESS', 'FINISHED'));

create table public.trial_session (
    id uuid primary key references public.play_session(id) on delete cascade,
    token_hash varchar(64) not null,
    beta_session_id uuid not null,
    story_id varchar(120) not null,
    user_id uuid references public.app_user(id) on delete cascade,
    reading jsonb not null default '{}',
    reading_revision bigint not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index ix_trial_session_user on public.trial_session(user_id);
create table public.trial_activity (
    session_id uuid primary key references public.activity_session(id) on delete cascade,
    trial_id uuid not null references public.trial_session(id) on delete cascade,
    activity varchar(32) not null,
    checkpoint jsonb not null default '{}',
    revision bigint not null default 0,
    unique(trial_id, activity)
);
alter table public.launch_notification_requests add column trial_id uuid references public.trial_session(id) on delete set null;
create index ix_launch_notification_trial on public.launch_notification_requests(trial_id) where trial_id is not null;

-- Retention/deletion must remove the child records before their capability mapping disappears.
create function public.erase_trial_records() returns trigger language plpgsql as $$
begin
    delete from public.conversation_record where session_id=old.id or session_id in
        (select session_id from public.trial_activity where trial_id=old.id);
    delete from public.credential_issue where session_id in
        (select session_id from public.trial_activity where trial_id=old.id);
    delete from public.activity_work where session_id in
        (select session_id from public.trial_activity where trial_id=old.id);
    delete from public.activity_session where id in
        (select session_id from public.trial_activity where trial_id=old.id);
    return old;
end;
$$;
create trigger erase_trial_records before delete on public.trial_session
    for each row execute function public.erase_trial_records();
