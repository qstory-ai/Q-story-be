-- 가입 안내 메일 겨울방학 모험대 '사전 신청' 단계 버튼을 사전 신청 페이지(/winter)로 바꾼다(12-27).
-- 노션 「Sprint 3 총정리」 광고배너 표에서 사전신청 기간 웰컴메일은 '사전신청 상세 이동'이다. 지금은 회원 홈(login?next=/)으로 간다.
-- 문구와 버튼 글자는 그대로 둔다. 메일을 그릴 때 EventBlockRenderer가 주소 끝에 from=email을 붙여 메일 유입을 따로 센다.
-- 둘째 단계 이름과 주소가 177 원문과 같을 때만 바꾼다. 관리자 화면에서 이미 고친 값은 건드리지 않는다.
update public.mail_event
   set phases = jsonb_set(phases, '{1,buttonUrl}', to_jsonb('https://demo.qstory.ai.kr/winter'::text)),
       updated_at = now()
 where code = 'winter-2027-1'
   and phases -> 1 ->> 'name' = '사전 신청'
   and phases -> 1 ->> 'buttonUrl' = 'https://demo.qstory.ai.kr/login?next=/';
