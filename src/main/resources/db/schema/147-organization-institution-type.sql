-- 웹사이트 개편 ORG-S1(기관 등록). 원장이 기관 유형을 적는다("유치원", "어린이집", "학원" 같은 자유 문구, 선택).
-- 공공 기관 목록에서 고른 곳은 그 종류(public_institution.kind)가 따로 있다. 목록에 없어 직접 입력한 기관도 유형을 남기려고 둔다.
alter table public.organization add column if not exists institution_type varchar(40);
