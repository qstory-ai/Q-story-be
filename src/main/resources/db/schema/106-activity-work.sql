alter table public.realtime_image drop constraint if exists realtime_image_kind_check;
alter table public.realtime_image add constraint realtime_image_kind_check check (kind in ('BRANCH', 'ATTEMPT', 'ACTIVITY'));

create table if not exists public.tutor_story_activity (
 id uuid primary key,
 owner_id uuid not null references public.app_user(id) on delete cascade,
 lesson_id uuid references public.lesson(id) on delete cascade,
 tutor_student_id uuid references public.tutor_student(id) on delete cascade,
 story_id varchar(64) not null,
 activity_type varchar(32) not null check (activity_type in ('PRE_READING','REPORTER','AUTHOR','ROBOT')),
 payload jsonb not null,
 created_at timestamptz not null default now()
);
create index if not exists tutor_story_activity_owner_idx on public.tutor_story_activity(owner_id, story_id, created_at desc);
alter table public.tutor_story_activity enable row level security;
