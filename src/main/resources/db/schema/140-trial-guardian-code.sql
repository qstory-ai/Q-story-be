-- 무료 체험 보호자 코드. 체험 시작 때 보호자가 6자리 코드를 정하면
-- 독후 활동을 마친 아이 화면에서 리포트로 넘어갈 때 그 코드를 다시 묻는다(시안 TR-05).
-- 코드는 체험 id를 섞은 SHA-256 해시만 둔다. 다섯 번 틀리면 5분 동안 확인을 막는다.
alter table public.trial_session add column if not exists guardian_code_hash varchar(64);
alter table public.trial_session add column if not exists guardian_code_failures integer not null default 0;
alter table public.trial_session add column if not exists guardian_code_locked_until timestamptz;
