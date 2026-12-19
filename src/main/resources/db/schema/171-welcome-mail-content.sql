-- 가입 안내 메일을 디자인된 틀로 바꾼다(Sprint 3 관리 '회원가입 후 안내메일' 시안, 12-19).
-- 디자인(표 레이아웃, 이미지 10장)은 코드에 고정하고 운영자가 고치는 섹션별 문구만 여기에 JSON으로 둔다.
-- 비어 있으면 코드의 기본 문구(시안 그대로)를 쓴다. 예전 subject, body, image 칸은 그대로 두지만 가입 안내 메일은 더 쓰지 않는다.
alter table public.mail_template add column if not exists content jsonb;
