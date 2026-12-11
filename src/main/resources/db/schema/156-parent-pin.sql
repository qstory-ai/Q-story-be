-- 부모 계정 비밀번호(PIN). 웹에서 부모가 로그인한 기기를 아이가 쓸 때 부모 리포트를 열기 전에 숫자 6자리를 묻는다.
-- 무료 체험 보호자 코드(trial_session.guardian_code_*)와 같은 방식이다. 숫자 자체는 두지 않고 계정 id를 섞은 SHA-256 해시만 둔다.
-- 다섯 번 틀리면 parent_pin_locked_until까지 5분 동안 확인을 막는다. 비밀번호를 정하지 않은 계정은 hash가 null이다.
alter table public.app_user
    add column if not exists parent_pin_hash varchar(64),
    add column if not exists parent_pin_failures integer not null default 0,
    add column if not exists parent_pin_locked_until timestamptz,
    add column if not exists parent_pin_updated_at timestamptz;
