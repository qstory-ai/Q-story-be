-- QA 공용 테스트 계정 표시(보호자·선생님·기관 한 개씩). 승인된 QA가 /v1/qa/test-session으로 이 계정 세션을 받는다.
-- 통계·리포트 메일·마케팅 메일 대상에서 빼고 비밀번호 변경·탈퇴·실결제를 막는 데 쓴다.
alter table public.app_user
    add column qa_test_account boolean not null default false;

create index app_user_qa_test_account_idx on public.app_user (role)
    where qa_test_account and deleted_at is null;
