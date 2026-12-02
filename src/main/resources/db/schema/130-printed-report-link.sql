-- Persistent printed QR; login and normal report permissions are still required.
alter table public.story_completion add column if not exists parent_report_token varchar(43);
alter table public.story_completion add column if not exists parent_report_claim_code varchar(16);
create unique index if not exists ux_story_completion_parent_report_token
    on public.story_completion (parent_report_token) where parent_report_token is not null;
