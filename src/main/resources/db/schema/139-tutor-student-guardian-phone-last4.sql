-- 유치원 파일럿. 교사가 반을 만들고 아이를 미리 명단에 올릴 때 보호자 번호 뒷자리 4자리를 함께 적는다.
-- 학부모는 반 코드 하나로 들어와 명단에서 아이 이름을 눌러 연결한다. 같은 이름이 있을 때 뒷자리로 구분한다.
-- 전체 번호가 아니라 4자리만 둬서 문자 발송 동의(trial_guardian_contact)와 섞지 않는다.
alter table public.tutor_student add column if not exists guardian_phone_last4 varchar(4);
