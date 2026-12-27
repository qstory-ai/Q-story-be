-- 겨울방학 그림책 모험대 1기 구매(189). 결제는 계좌이체만 받는다.
-- 보호자가 주문하면 입금 대기(PENDING)가 되고 24시간 안에 입금해야 한다. 관리자가 통장을 보고 입금 확인을 누르면
-- 이용권이 열린다(PAID). 기한이 지나면 서버가 EXPIRED로 바꾼다.
-- 금액이나 입금자 이름이 달라 보호자가 입금 정보를 보내면 CHECKING이다. 환불은 보호자가 요청(REFUND_REQUESTED)하고
-- 관리자가 처리(REFUNDED)한다. 환불 요청 중에는 이용권이 그대로 열려 있다.
-- 반(cohort)과 이용 기간은 주문할 때 정한다. 1월 6일까지 주문하면 정규반(1/4~2/3), 그 뒤는 앵콜반(1/11~2/10)이다.
-- 금액은 주문할 때 값을 그대로 남긴다. 사전신청한 계정이면 할인(discount)이 붙는다.
create sequence if not exists public.winter_order_no_seq start with 101;

create table if not exists public.winter_order (
    id uuid primary key,
    order_no text not null unique,
    event_code text not null,
    user_id uuid not null references public.app_user(id) on delete cascade,
    account_email varchar(320),
    product text not null check (product in ('BASIC')),
    list_price integer not null check (list_price >= 0),
    discount integer not null check (discount >= 0),
    amount integer not null check (amount >= 0),
    prereg_id uuid references public.winter_prereg(id) on delete set null,
    cohort text not null check (cohort in ('REGULAR', 'ENCORE')),
    access_starts_on date not null,
    access_ends_on date not null,
    status text not null check (status in ('PENDING', 'CHECKING', 'PAID', 'CANCELED', 'EXPIRED',
                                          'REFUND_REQUESTED', 'REFUNDED')),
    terms_agreed_at timestamptz not null,
    deposit_deadline_at timestamptz not null,
    -- 보호자가 보낸 입금 정보(ORD-03). 글자 그대로 남긴다.
    depositor_name text,
    deposited_at_text text,
    deposited_amount_text text,
    check_requested_at timestamptz,
    paid_at timestamptz,
    confirmed_by uuid references public.app_user(id) on delete set null,
    canceled_at timestamptz,
    expired_at timestamptz,
    refund_requested_at timestamptz,
    refunded_at timestamptz,
    admin_note text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- 한 계정에 살아 있는 주문(입금 대기, 확인 중, 이용 중, 환불 요청)은 하나만 있다.
create unique index if not exists winter_order_active_user_uidx
    on public.winter_order (event_code, user_id)
    where status in ('PENDING', 'CHECKING', 'PAID', 'REFUND_REQUESTED');
create index if not exists winter_order_user_idx on public.winter_order (user_id, created_at desc);
create index if not exists winter_order_status_idx on public.winter_order (status, created_at desc);

-- 앱 서버(DB 소유자)만 읽고 쓴다.
alter table public.winter_order enable row level security;

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.winter_order from anon';
        execute 'revoke all on sequence public.winter_order_no_seq from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.winter_order from authenticated';
        execute 'revoke all on sequence public.winter_order_no_seq from authenticated';
    end if;
end
$$;
