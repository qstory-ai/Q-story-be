-- 모험대 1기 프리미엄 주문(191). 189는 기본형(BASIC)만 받았다.
-- 프리미엄은 맞춤 PDF와 실물책 1권 배송이 붙는다. 금액은 주문할 때 값을 그대로 남기므로 칸은 늘지 않는다.
-- 189의 칼럼 check는 이름 없이 만들어 Postgres가 winter_order_product_check로 지었다.
alter table public.winter_order drop constraint if exists winter_order_product_check;
alter table public.winter_order add constraint winter_order_product_check check (product in ('BASIC', 'PREMIUM'));
