-- 기관 관리자 가입 화면(시안 COM-06C)의 "업무용 전화번호". 기관 운영 문의를 담당자에게 할 때 쓴다.
-- 선택 항목이고 기관 관리자(DIRECTOR) 가입에서만 저장한다. 숫자만 남겨 둔다(예: 0212345678).
-- 탈퇴하면 AccountErasureService가 다른 개인 정보와 함께 비운다.
alter table public.app_user add column if not exists work_phone varchar(11);
