-- 아이 프로필 등록 화면(PAR-01)의 출생 월. 1-12. 예전 프로필은 값이 없어서 nullable 이다.
-- 연령대 계산은 지금처럼 birth_year 만 쓴다.
alter table public.parent_child add column if not exists birth_month integer;
