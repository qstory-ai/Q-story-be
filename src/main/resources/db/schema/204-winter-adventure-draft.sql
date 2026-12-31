-- 204: 그림책 모험대 진행 중 기록(이어 하기).
-- 아이가 모험을 하다 멈추면 어디까지 했는지와 그때까지 한 대답을 한 줄로 둔다. 아이·주차·요일마다 한 줄이다.
-- 다른 기기나 다시 로그인한 뒤에도 그 자리부터 잇게 하려고 둔다. 같은 기기 새로고침은 브라우저 저장소로도 잇는다.
-- 모험을 끝까지 마치면 winter_adventure_step에 남고, 그보다 오래된 이 줄은 더 쓰지 않는다(읽을 때 지운다).
-- 아이 프로필을 지우면 같이 지운다. 보호자 탈퇴 때는 AccountErasureService가 지운다.
create table if not exists public.winter_adventure_draft (
    id uuid primary key,
    child_id uuid not null references public.parent_child(id) on delete cascade,
    week smallint not null check (week between 1 and 4),
    step text not null check (step in ('READ', 'TALK', 'CREATE')),
    payload jsonb not null default '{}'::jsonb,
    updated_at timestamptz not null,
    unique (child_id, week, step)
);

create index if not exists winter_adventure_draft_child_idx on public.winter_adventure_draft (child_id);
