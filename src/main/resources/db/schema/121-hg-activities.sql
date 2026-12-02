-- 기본 동화 HG(헨젤과 그레텔)에도 독서 전후 활동을 연다.
-- /demo는 HG를 띄운다. 그동안 HG는 activities가 null이라 데모에서는 읽기만 할 수 있었다.
--
-- 1. 열 활동은 책 읽기 전(PRE_READING), 꼬마 기자단(REPORTER), 동화작가(AUTHOR) 세 가지다.
--    기자단은 HG 인물 카드가 화면에 이미 있고, 동화작가는 120에서 HG 문구를 미리 넣어 두었다.
--    로봇 만들기(ROBOT)는 "주인공 옆의 로봇 친구" 이야기라 HG와 맞지 않아 열지 않는다.
--    이미 누가 활동을 정해 두었으면(activities가 null이 아니면) 건드리지 않는다.
-- 2. 활동 문구가 쓰는 이야기 변수. 기본값("주인공", "로봇 친구")이 HG 화면에 나오지 않게 남매 이름을 넣는다.
--    고르기 카드의 "{buddy:을/를} 인터뷰하고"가 "그레텔을 인터뷰하고"로 나온다.
update public.story
   set activities = '["PRE_READING", "REPORTER", "AUTHOR"]'::jsonb
 where id = 'HG' and activities is null;

insert into public.activity_content (activity, story_id, content)
select 'COMMON', 'HG', '{"vars": {"hero": "헨젤", "buddy": "그레텔"}}'::jsonb
 where exists (select 1 from public.story where id = 'HG')
on conflict (activity, story_id) where story_id is not null do nothing;
