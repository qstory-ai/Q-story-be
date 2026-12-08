-- 웹사이트 개편 TUT-S2(첫 반 만들기). 선생님이 반을 만들 때 대상 연령을 선택으로 적는다("만 5세" 같은 자유 문구).
-- 아이별 나이(tutor_student.age_band)와 따로 둔다. 반 전체의 안내용이라 비어 있어도 된다.
alter table public.class_group add column if not exists target_age varchar(20);
