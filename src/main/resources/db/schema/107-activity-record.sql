-- 독서 후 활동(꼬마 기자단 등)의 대화와 결과를 DB에 남긴다.
--
-- 1) conversation_record.activity: 어느 활동에서 나온 말인지. 상시 대화 턴(COMPANION_TURN)에 더해
--    인물이 먼저 건넨 질문(ACTIVITY_QUESTION)과 아이가 기사에 넣기로 한 생각(ACTIVITY_THOUGHT)도
--    같은 세션(session_id)으로 쌓인다. 결과를 만들 때 서버는 이 행들을 읽어 AI에 넘긴다.
--    읽는 쪽(ActivityRecordReader)은 같은 세션이면서 같은 사용자가 남긴 행만 읽는다.
alter table public.conversation_record add column if not exists activity varchar(32);
create index if not exists conversation_record_session_activity_idx
    on public.conversation_record (session_id, activity, recorded_at);

-- 2) activity_work: AI가 만든 활동 결과(신문 · 이어 쓴 이야기 · 로봇 활동지)를 만든 그대로 남긴다.
--    layout은 활동별 지면 값(신문이면 사진 설명 · 실은 인터뷰 · 기자의 생각 · 몇 번째 기사인지)이다.
--    아이의 발화가 들어 있으므로 탈퇴 시 user_id로 지우고, 아이 · 학생 행이 지워지면 함께 지운다.
create table if not exists public.activity_work (
    id uuid primary key,
    created_at timestamptz not null default now(),
    session_id uuid not null,
    story_id varchar(255) not null references public.story(id) on delete cascade,
    activity varchar(32) not null check (activity in ('REPORTER', 'AUTHOR', 'ROBOT')),
    user_id uuid,
    user_role varchar(32),
    child_id uuid references public.parent_child(id) on delete cascade,
    tutor_student_id uuid references public.tutor_student(id) on delete cascade,
    lesson_id uuid references public.lesson(id) on delete set null,
    title text not null,
    body text not null,
    layout jsonb not null default '{}'::jsonb,
    model_id varchar(255),
    prompt_version varchar(255)
);
create index if not exists activity_work_session_idx on public.activity_work (session_id, created_at);
create index if not exists activity_work_user_idx on public.activity_work (user_id, activity, created_at);
create index if not exists activity_work_child_idx on public.activity_work (child_id, activity, created_at);
create index if not exists activity_work_tutor_student_idx on public.activity_work (tutor_student_id, activity, created_at);
alter table public.activity_work enable row level security;
