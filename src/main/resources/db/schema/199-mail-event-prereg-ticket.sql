-- 가입 안내 메일 겨울방학 모험대 블록을 피그마 MAIL-02 04 섹션(3164:9854) 새 시안에 맞춘다(12-29).
-- 시안은 본문 둘째 문단이 '시작한 날부터 4주 동안'으로 바뀌고, 목록 이름이 요일(월/수/금) 대신 1/2/3이다.
-- 사전 신청 단계는 분홍 강조 한 줄(badge), 노란 티켓 안 가격표(prices)와 기간(periods)이 새로 생겼다. 그리는 쪽은 EventBlockRenderer.
-- 가격은 12-27 확정값(기본형 24,900원→19,900원, 프리미엄 59,900원→49,900원)이다.
-- 177·186·188을 거친 지금 값과 같을 때만 바꾼다. 관리자 화면에서 이미 고친 칸은 건드리지 않는다.

update public.mail_event
   set block = jsonb_set(block, '{intro}', to_jsonb(
           '방학 동안 아이와 꾸준히 책을 읽고 싶어도,' || chr(10) || '매번 책을 고르고 놀이까지 준비하기는 쉽지 않죠.' || chr(10) || chr(10)
           || '**시작한 날부터 4주 동안 매주 새 그림책 한 편과**' || chr(10) || '**그다음에 할 놀이까지 Q-Story가 준비할게요.**')),
       updated_at = now()
 where code = 'winter-2027-1'
   and block ->> 'intro' = '방학 동안 아이와 꾸준히 책을 읽고 싶어도,' || chr(10) || '매번 책을 고르고 놀이까지 준비하기는 쉽지 않죠.' || chr(10) || chr(10)
           || '**1월 한 달, 매주 새 그림책 한 편과**' || chr(10) || '**그다음에 할 놀이까지 Q-Story가 준비할게요.**';

update public.mail_event
   set block = jsonb_set(jsonb_set(jsonb_set(block, '{schedule,0,label}', '"1"'), '{schedule,1,label}', '"2"'), '{schedule,2,label}', '"3"'),
       updated_at = now()
 where code = 'winter-2027-1'
   and jsonb_array_length(block -> 'schedule') = 3
   and block #>> '{schedule,0,label}' = '월'
   and block #>> '{schedule,1,label}' = '수'
   and block #>> '{schedule,2,label}' = '금';

update public.mail_event
   set phases = jsonb_set(phases, '{1}', (phases -> 1) || jsonb_build_object(
           'notice', '지금 사전 신청하면' || chr(10) || '**최대 10,000원 할인**돼요.' || chr(10) || chr(10)
                     || '사전 신청을 놓쳐도 1월 이용권은' || chr(10) || '1월 11일까지 일반가로 구매할 수 있어요.',
           'buttonLabel', '사전 신청하러 가기 →',
           'badge', '1월 3일까지 사전 신청하면 최대 10,000원 할인!',
           'prices', '[{"name": "기본형", "discount": "5,000원 할인", "list": "24,900원", "sale": "19,900원"},
                       {"name": "프리미엄", "discount": "10,000원 할인", "list": "59,900원", "sale": "49,900원"}]'::jsonb,
           'periods', '[{"label": "사전 신청 기간", "value": "12월 28일~1월 3일"},
                        {"label": "1월 이용권 구매 기간", "value": "1월 11일까지"}]'::jsonb)),
       updated_at = now()
 where code = 'winter-2027-1'
   and phases -> 1 ->> 'name' = '사전 신청'
   and phases -> 1 ->> 'notice' = '**1월 3일**까지' || chr(10) || '사전 신청을 받아요.' || chr(10) || chr(10)
           || '사전 신청 시, 1월 4일부터 4주 이용권을' || chr(10) || '할인가로 구매할 수 있어요.'
   and phases -> 1 ->> 'buttonLabel' = '4주 프로그램과 할인 혜택 보기 →';
