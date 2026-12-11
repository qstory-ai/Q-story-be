-- 가입 이메일 인증(2026-12-09). 가입 1단계에서 이메일로 6자리 코드를 보내고, 맞히면 가입 요청에 실을 인증 토큰을 준다.
-- 코드와 토큰은 SHA-256 해시만 저장한다. 계정이 생기기 전 단계라 app_user를 가리키지 않고 이메일로만 묶는다.
-- 하루 지난 행은 EmailVerificationService가 지운다.
create table if not exists public.email_verification (
    id uuid primary key,
    email varchar(320) not null,
    code_hash varchar(64) not null,
    attempts integer not null default 0,
    expires_at timestamptz not null,
    verified_at timestamptz,
    token_hash varchar(64) unique,
    token_expires_at timestamptz,
    consumed_at timestamptz,
    created_at timestamptz not null
);

create index if not exists email_verification_email_idx
    on public.email_verification (email, created_at desc);
create index if not exists email_verification_created_idx
    on public.email_verification (created_at);

alter table public.email_verification enable row level security;

-- 이메일 인증을 거쳐 가입했거나 소셜 계정으로 가입한 시각. 그 전 계정은 비어 있다.
alter table public.app_user add column if not exists email_verified_at timestamptz;
