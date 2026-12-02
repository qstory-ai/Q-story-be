-- Shared QA findings; personal navigation is scoped to the authenticated account.
create table public.qa_check (
    path text primary key,
    screen jsonb not null,
    status text not null check (status in ('UNREVIEWED', 'ISSUE', 'RETEST', 'PASSED')),
    version integer not null default 1,
    updated_by uuid not null references public.app_user(id),
    updated_at timestamptz not null default now(),
    release text not null default ''
);
create table public.qa_issue (
    id uuid primary key,
    path text not null references public.qa_check(path),
    screen jsonb not null,
    description text not null,
    transcript jsonb not null default '[]',
    release text not null default '',
    status text not null check (status in ('ISSUE', 'RETEST', 'PASSED')),
    version integer not null default 1,
    reporter_id uuid not null references public.app_user(id),
    updated_by uuid not null references public.app_user(id),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);
create index qa_issue_created_idx on public.qa_issue(created_at desc, id);
create index qa_issue_path_idx on public.qa_issue(path, status);
create table public.qa_screen (
    user_id uuid not null references public.app_user(id),
    path text not null,
    screen jsonb not null,
    favorite boolean not null default false,
    visited_at timestamptz,
    primary key (user_id, path)
);
create index qa_screen_recent_idx on public.qa_screen(user_id, visited_at desc);
-- Never expose internal findings through a public Supabase table endpoint.
alter table public.qa_check enable row level security;
alter table public.qa_issue enable row level security;
alter table public.qa_screen enable row level security;
