-- 아이용 흐름 개편(서재, 책 상세, 독서 전후 활동).
-- 1) 서재 카드와 책 상세에 보일 지은이와 키워드, 이 이야기에 붙은 활동 목록.
--    activities는 PRE_READING / REPORTER / AUTHOR / ROBOT 가운데 이 이야기에 대본이 있는 것만 담는다. null이면 활동이 없다.
alter table public.story add column if not exists author varchar(100);
alter table public.story add column if not exists keywords jsonb;
alter table public.story add column if not exists activities jsonb;

update public.story
   set author = '그림 형제', keywords = '["남매", "숲", "용기", "지혜"]'::jsonb
 where id = 'HG' and author is null;
update public.story
   set author = '큐스토리', keywords = '["잠", "로봇 친구", "상상", "약속"]'::jsonb,
       activities = '["PRE_READING", "REPORTER", "AUTHOR", "ROBOT"]'::jsonb
 where id = 'SLEEP' and author is null;

-- 2) 아이별 읽기 진행. 이야기마다 한 줄이다. 기기를 바꿔도 서재의 읽는 중, 다 읽은 탭과 장 상태가 이어진다.
--    다시 읽기 시작해도 completed_at은 남는다.
create table if not exists public.child_reading_progress (
    id uuid primary key,
    child_id uuid not null references public.parent_child(id) on delete cascade,
    story_id varchar(64) not null,
    scene_id varchar(64),
    status varchar(16) not null,
    started_at timestamptz not null,
    updated_at timestamptz not null,
    completed_at timestamptz,
    unique (child_id, story_id)
);

-- 3) 독서 전후 활동에서 아이가 남긴 결과. 활동을 마칠 때마다 한 줄씩 쌓인다.
create table if not exists public.child_story_activity (
    id uuid primary key,
    child_id uuid not null references public.parent_child(id) on delete cascade,
    story_id varchar(64) not null,
    activity_type varchar(32) not null,
    payload jsonb not null,
    created_at timestamptz not null
);

create index if not exists child_story_activity_child_created_idx
    on public.child_story_activity (child_id, created_at desc);
