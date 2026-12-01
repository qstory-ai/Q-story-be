-- 독서 후 활동 한 번(세션)과 그 안의 대화를 짝지어 남긴다.
-- conversation_record는 모든 발화를 시간순으로 쌓는 원장이라 활동별로 묶어 보기 어렵다. 그래서 활동 세션 단위로 따로 모은다.
-- id는 화면이 만든 sessionId 그대로다(conversation_record.session_id, activity_work.session_id와 같은 값).
create table if not exists public.activity_session (
    id uuid primary key,
    story_id varchar(120) not null,
    activity varchar(32) not null check (activity in ('REPORTER', 'AUTHOR', 'ROBOT')),
    user_id uuid,
    user_role varchar(32),
    child_id uuid,
    tutor_student_id uuid,
    lesson_id uuid,
    -- 아이가 다음에 답할 질문(인물이나 큐돌이가 마지막으로 한 말). 다음 턴의 question_text가 된다.
    pending_prompt text,
    -- 아이가 결과에 넣기로 한 생각(꼬마 기자단의 기자의 생각 한마디).
    thought text,
    status varchar(16) not null default 'IN_PROGRESS' check (status in ('IN_PROGRESS', 'FINISHED')),
    started_at timestamptz not null,
    finished_at timestamptz
);
create index if not exists ix_activity_session_user on public.activity_session (user_id, activity, started_at desc);
create index if not exists ix_activity_session_child on public.activity_session (child_id, activity, started_at desc) where child_id is not null;
create index if not exists ix_activity_session_student on public.activity_session (tutor_student_id, activity, started_at desc) where tutor_student_id is not null;
create index if not exists ix_activity_session_started on public.activity_session (started_at);

-- 한 행이 질문 하나와 아이의 답, 그 답에 돌아온 말 한 쌍이다. seq는 세션 안 순서(1부터).
create table if not exists public.activity_turn (
    id uuid primary key,
    session_id uuid not null references public.activity_session (id) on delete cascade,
    seq integer not null,
    question_text text,
    question_speaker_id varchar(80),
    child_text text,
    reply_text text,
    reply_speaker_id varchar(80),
    route varchar(64),
    input_mode varchar(16),
    -- 인물이 엉뚱한 말을 부드럽게 돌린 턴(GENTLE_REDIRECT). 결과에는 쓰지 않는다.
    redirected boolean not null default false,
    asked_at timestamptz,
    answered_at timestamptz,
    unique (session_id, seq)
);

-- 기사(activity_work) 한 편을 보호자에게 메일로 보낸 기록. work_id가 유일해서 같은 기사는 한 번만 보낸다.
-- 받는 주소는 남기지 않는다. 누구에게 갔는지는 recipient_user_id로만 안다.
create table if not exists public.activity_report_mail (
    id uuid primary key,
    work_id uuid not null unique references public.activity_work (id) on delete cascade,
    session_id uuid not null,
    recipient_user_id uuid,
    status varchar(16) not null check (status in ('PENDING', 'SENT', 'FAILED', 'SKIPPED')),
    reason varchar(120),
    created_at timestamptz not null,
    sent_at timestamptz
);
create index if not exists ix_activity_report_mail_recipient on public.activity_report_mail (recipient_user_id, created_at desc);
