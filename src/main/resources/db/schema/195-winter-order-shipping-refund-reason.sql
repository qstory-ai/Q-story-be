-- 195: 프리미엄 주문의 배송지와 환불 사유를 남긴다.
-- 프리미엄은 실물 그림책 한 권을 보낸다. 받는 분 이름, 연락처, 우편번호, 주소, 상세 주소를 주문에 적는다.
-- ship_agreed_at은 배송지 개인정보 수집·이용에 동의한 시각이다. 보관은 배송 완료 후 3개월이고 지금은 사람이 지운다.
-- 연락처는 숫자만 남긴다. 기본형과 관리자 부여 주문은 모두 null이다.
-- refund_reason은 보호자가 환불을 요청할 때 고른 사유다. 고르지 않으면 null이다.
alter table public.winter_order
    add column if not exists ship_name text,
    add column if not exists ship_phone text,
    add column if not exists ship_zip text,
    add column if not exists ship_address text,
    add column if not exists ship_address_detail text,
    add column if not exists ship_agreed_at timestamptz,
    add column if not exists refund_reason text;

alter table public.winter_order drop constraint if exists winter_order_refund_reason_check;
alter table public.winter_order add constraint winter_order_refund_reason_check
    check (refund_reason in ('SCHEDULE', 'NOT_INTERESTED', 'HARD_TO_USE', 'OTHER'));
