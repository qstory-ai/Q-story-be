-- 반 연동 개편(2026-12-08). 번호가 바뀌었거나 뒷자리를 여러 번 틀린 보호자가 담임에게 연결을 요청한다.
-- 담임·원장이 반 관리 화면에서 수락하면 그 학생과 보호자가 이어지고, 거절하면 요청만 닫힌다.
create table if not exists public.class_link_request (
    id uuid primary key,
    class_group_id uuid not null references public.class_group(id) on delete cascade,
    tutor_student_id uuid not null references public.tutor_student(id) on delete cascade,
    parent_user_id uuid not null references public.app_user(id) on delete cascade,
    -- 보호자가 이미 등록한 아이 프로필을 골랐으면 그 아이. 없으면 아래 이름·출생연도로 수락 때 프로필을 만든다.
    child_id uuid references public.parent_child(id) on delete set null,
    child_name varchar(60),
    child_birth_year integer,
    status varchar(16) not null check (status in ('PENDING', 'ACCEPTED', 'REJECTED')),
    created_at timestamptz not null,
    decided_at timestamptz
);

create unique index if not exists class_link_request_pending_uidx
    on public.class_link_request (tutor_student_id, parent_user_id) where status = 'PENDING';
create index if not exists class_link_request_class_idx
    on public.class_link_request (class_group_id, status, created_at desc);

alter table public.class_link_request enable row level security;
