-- 겨울방학 그림책 모험대 1기 대상 나이를 5~7세에서 4~9세로 바꾼다(12-23 기획 요청).
-- 가입 안내 메일의 사전 신청 예고, 사전 신청 두 단계가 같은 머리 라벨(block.eyebrow)을 쓰므로 이 한 칸만 고친다.
-- 지금 값이 174·177 원문과 같을 때만 바꾼다. 관리자 화면에서 이미 고친 값은 건드리지 않는다.
update public.mail_event
   set block = jsonb_set(block, '{eyebrow}', to_jsonb('겨울방학 그림책 모험대 1기 · 4~9세'::text)),
       updated_at = now()
 where code = 'winter-2027-1'
   and block ->> 'eyebrow' = '겨울방학 그림책 모험대 1기 · 5~7세';
