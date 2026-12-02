-- QA 가입자는 승인 전까지 내부 도구에 접근할 수 없다. QA와 STAFF는 별도 역할이다.
alter table public.app_user drop constraint if exists app_user_role_check;
alter table public.app_user add constraint app_user_role_check
    check (role in ('DIRECTOR', 'CLASS_ACCOUNT', 'PARENT', 'TUTOR', 'STAFF', 'QA'));

alter table public.app_user
    add column qa_access_status text check (qa_access_status in ('PENDING', 'APPROVED', 'REJECTED', 'SUSPENDED')),
    add column qa_requested_at timestamptz,
    add column qa_reviewed_at timestamptz,
    add column qa_reviewed_by uuid references public.app_user(id),
    add column qa_account_manager boolean not null default false;

create index app_user_qa_requests_idx on public.app_user (qa_requested_at desc)
    where qa_access_status is not null and deleted_at is null;
