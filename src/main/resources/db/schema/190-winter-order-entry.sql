-- 겨울방학 모험대 주문(189)에 구매 화면 유입 경로를 남긴다.
-- 전단지·포스터 QR은 /winter?utm_source=flyer&utm_medium=offline&utm_campaign=winter_beta 하나로 두 주 동안 쓴다.
-- 1/4부터 같은 주소가 구매 화면이 되므로, 주문할 때 그 주소의 utm과 진입 경로(entry_from)를 주문에 같이 적는다.
-- 값은 서버가 영문·숫자·한글과 - _ . 만 남기고 80자로 자른다. 없으면 null이다.
alter table public.winter_order add column if not exists entry_from text;
alter table public.winter_order add column if not exists utm_source text;
alter table public.winter_order add column if not exists utm_medium text;
alter table public.winter_order add column if not exists utm_campaign text;
