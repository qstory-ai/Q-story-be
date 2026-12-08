-- 반 연동 개편(2026-12-08). 보호자가 반 코드로 들어와 출석표에서 아이를 고르면, 선생님이 적어 둔 보호자 번호 뒷자리
-- 4자리를 입력해 한 번 더 확인한다. 뒷자리는 이제 명단 응답에 싣지 않고 서버에서만 비교한다.
-- 틀린 횟수를 보호자·학생 쌍마다 센다. 3번 틀리면 더 시도하지 못하고 선생님께 연결 요청을 보내야 한다.
create table if not exists public.class_link_attempt (
    id uuid primary key,
    parent_user_id uuid not null references public.app_user(id) on delete cascade,
    tutor_student_id uuid not null references public.tutor_student(id) on delete cascade,
    failed_count integer not null default 0,
    last_failed_at timestamptz,
    unique (parent_user_id, tutor_student_id)
);

alter table public.class_link_attempt enable row level security;
