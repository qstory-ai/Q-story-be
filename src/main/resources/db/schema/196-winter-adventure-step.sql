-- 196: 그림책 모험대 아이별 모험 기록.
-- 주마다 월(READ)·수(TALK)·금(CREATE) 세 번의 모험이 있다. 아이가 한 번을 끝까지 마치면 한 줄이 생긴다.
-- 같은 모험을 다시 하면 같은 줄의 payload와 updated_at만 바뀐다. completed_at은 처음 마친 때로 남는다.
-- payload에는 아이가 한 말과 고른 것이 들어간다. 리포트와 모험록이 이 값을 읽는다.
-- 아이 프로필을 지우면 같이 지운다.
create table if not exists public.winter_adventure_step (
    id uuid primary key,
    child_id uuid not null references public.parent_child(id) on delete cascade,
    week smallint not null check (week between 1 and 4),
    step text not null check (step in ('READ', 'TALK', 'CREATE')),
    story_id varchar(64),
    payload jsonb not null default '{}'::jsonb,
    completed_at timestamptz not null,
    updated_at timestamptz not null,
    unique (child_id, week, step)
);

create index if not exists winter_adventure_step_child_idx on public.winter_adventure_step (child_id);
