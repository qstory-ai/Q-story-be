-- 체험 모드(104) 보호자 문자 연락처. 도서관 체험은 행사 전에 보호자 가입을 안내하기 어려워서, 선생님이 현장에서 아이를
-- 올릴 때 보호자 휴대폰 번호를 같이 받고 체험이 끝난 뒤 운영진이 "집에서 한 번 더 해 보세요" 문자를 손으로 보낸다.
-- 문자에는 그 아이의 보호자 연결 링크(반 코드 + parent_claim_code)가 들어간다.
-- 번호는 문자 한 번을 위한 것이라 tutor_student에 두지 않고 따로 둔다. 학생이 지워지면 같이 지워지고,
-- 30일이 지나면 TrialGuardianContactRetentionScheduler가 지운다.
create table if not exists public.trial_guardian_contact (
    id uuid primary key,
    tutor_student_id uuid not null unique references public.tutor_student (id) on delete cascade,
    phone varchar(11) not null,
    consented_at timestamptz not null,
    created_at timestamptz not null,
    sent_at timestamptz
);
create index if not exists ix_trial_guardian_contact_created_at on public.trial_guardian_contact (created_at);
