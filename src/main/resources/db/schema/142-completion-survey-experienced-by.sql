-- 후기 첫 문항 "오늘 누가 체험했나요?"(FB-01). CHILD = 아이가 직접 이용, GUARDIAN_ONLY = 보호자만 둘러봄.
-- 예전 앱이 보낸 후기는 이 값이 없어서 nullable 이다.
alter table public.completion_surveys add column if not exists experienced_by varchar(20);
