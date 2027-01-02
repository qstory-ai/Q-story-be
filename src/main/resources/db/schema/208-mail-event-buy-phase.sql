-- 가입 안내 메일 겨울 블록에 3단계 '구매'를 더한다(1-2). 사전 신청이 1월 3일에 끝나도 1월 11일까지는 이용권을 살 수 있다.
-- 지금은 이벤트가 1월 4일 0시(KST)에 끝나서 그 뒤 가입자는 블록을 못 받는다. 끝을 1월 12일 0시(KST)로 늘리고
-- 1월 4일 0시(KST)부터는 구매 안내와 구매 화면(/winter?step=buy) 버튼이 나가게 한다. 문구는 지명 님 확인(1-2).
-- 201을 거친 지금 값(단계 2개, 1월 4일 0시 끝)과 같을 때만 바꾼다. 관리자 화면에서 이미 고쳤으면 건드리지 않는다.

update public.mail_event
   set phases = phases || jsonb_build_array(jsonb_build_object(
           'name', '구매',
           'startsAt', '2027-01-03T15:00:00Z',
           'endsAt', null,
           'notice', '1월 이용권은' || chr(10) || '**1월 11일까지** 구매할 수 있어요.' || chr(10) || chr(10)
                     || '사전 신청하신 분은 할인가로 구매돼요.',
           'periods', '[{"label": "1월 이용권 구매 기간", "value": "1월 4일~1월 11일"}]'::jsonb,
           'buttonLabel', '구매하기 →',
           'buttonUrl', 'https://demo.qstory.ai.kr/winter?step=buy')),
       ends_at = timestamptz '2027-01-11 15:00:00+00',
       updated_at = now()
 where code = 'winter-2027-1'
   and ends_at = timestamptz '2027-01-03 15:00:00+00'
   and jsonb_array_length(phases) = 2
   and phases -> 1 ->> 'name' = '사전 신청';
