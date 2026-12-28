-- 198: 그림책 모험대 주간 보호자 리포트의 정리 글.
-- 리포트의 대부분(아이가 한 말, 만든 작품, 마친 모험)은 winter_adventure_step(196)의 payload에서 바로 읽는다.
-- 여기에는 그 기록을 읽고 따로 정리한 글만 둔다. 큐돌이가 발견한 생각(observations)과 주말에 나눌 이야기(talk)다.
-- 아직 정리하지 않은 주는 줄이 없다. 리포트 화면은 그때 "정리하고 있어요" 안내를 보인다.
-- 아이 프로필을 지우면 같이 지운다.
create table if not exists public.winter_adventure_report (
    id uuid primary key,
    child_id uuid not null references public.parent_child(id) on delete cascade,
    week smallint not null check (week between 1 and 4),
    insights jsonb not null default '{}'::jsonb,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    unique (child_id, week)
);

create index if not exists winter_adventure_report_child_idx on public.winter_adventure_report (child_id);
