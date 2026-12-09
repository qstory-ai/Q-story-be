-- 헨젤과 그레텔(HG)에 독서 후 「나만의 집 짓기」를 연다(피그마 1896:4012 독서 후 · 나만의 집 짓기).
--
-- 1. 활동 흐름은 로봇 만들기(ROBOT)와 같다. 질문 세 개, 설계 노트, 활동지, 자격증 순서다.
--    그래서 새 활동을 만들지 않고 HG의 ROBOT 문구에 theme = HOUSE를 둔다.
--    FE는 theme을 보고 그림(안전모 쓴 큐돌이, 블록 집 카드)을 바꾸고, BE는 AI에게 ROBOT 대신 HOUSE로 넘겨 집을 묻고 그린다.
-- 2. 121에서 HG에 로봇을 열지 않았던 이유(주인공 옆 로봇 친구 이야기)는 집 짓기로 바꾸면 사라져서 ROBOT을 연다.
--    121이 넣은 세 활동 그대로일 때만 덧붙인다. 누가 활동을 따로 정해 두었으면 건드리지 않는다.
-- 3. 고르기 카드(PICK) 세 장 문구는 시안 그대로 HG에만 바꾼다.
-- 4. 자격증은 꿈의 집 건축가 자격증이다. 나머지 모양은 로봇공학자 자격증과 같다.
update public.story
   set activities = '["PRE_READING", "REPORTER", "AUTHOR", "ROBOT"]'::jsonb
 where id = 'HG' and activities = '["PRE_READING", "REPORTER", "AUTHOR"]'::jsonb;

insert into public.activity_content (activity, story_id, content)
select 'ROBOT', 'HG', $json${
  "theme": "HOUSE",
  "introHeading": "큐돌이의 특별 부탁!",
  "introText": "헨젤과 그레텔이 과자집을 발견했지? {subject} 나만의 신기한 집을 지어 보고 싶지 않아?",
  "labTag": "꿈의 집 공방",
  "designerNamed": "{name} 건축가",
  "robotName": "{designer}의 집",
  "noteTitle": "{designer}의 집 설계 노트",
  "sheetBrand": "Q-STORY DREAM HOUSE",
  "sheetIssue": "나만의 집 활동지 · 1호",
  "sheetTitle": "나만의 집 활동지",
  "sheetSubtitle": "내 생각으로 설계한 신기한 집을 소개해요!",
  "sheetQuote": "과자집보다 신기한 나만의 집",
  "sheetNameBand": "집 이름",
  "sheetNumberBand": "1호 집",
  "sheetCaption": "집 예시 그림 · 내가 상상한 모습은 설계 노트에 담았어요",
  "sheetIntroLabel": "내가 상상한 외형",
  "sheetJobLabel": "이런 기능이 있어요",
  "sheetReasonLabel": "이 집에서 하고 싶은 일",
  "confirmText": "집이 완성됐어!\n바꾸고 싶은 곳이 있어?",
  "doneTitle": "나만의 집 완성!",
  "doneText": "{designer}의 집 활동지와 자격증이 서재에 저장됐어. 엄마 아빠에게도 보여 줄게!",
  "generatingTitle": "집을 짓고 있어!",
  "generatingText": "큐돌이가 {designer}의 설계 노트로 집을 짓는 중이야",
  "madeTitle": "완성된 집을 확인해요",
  "generatingSteps": ["설계 노트 정리", "집 그리기", "활동지 꾸미기"],
  "moreTalkPrompt": "좋아! 설계 노트에 더 보태고 싶은 생각을 들려줘.",
  "build": "집 짓기",
  "sheetDone": "다 만들었어",
  "blueprintBrand": "MY DREAM HOUSE",
  "imageSlot": "AI가 그린 집 그림 자리",
  "reasonRow": "하고 싶은 일",
  "imageLabel": "내 생각으로 지은 집",
  "askLoading": "네 집을 함께 상상할 이야깃거리를 찾고 있어…",
  "typeGuide": "네 집에 대한 생각을 적어 줘.",
  "certScreenTitle": "꿈의 집 건축가 자격증이 나왔어!",
  "certCardTitle": "꿈의 집 건축가 자격증",
  "certBrand": "Q-STORY DREAM HOUSE",
  "certWorkLabel": "지은 집",
  "certIssuer": "큐스토리 꿈의 집 공방",
  "questions": [
    { "ask": "네 집은 어떻게 생겼으면 좋겠어?\n모양이나 장소, 재료를 자유롭게 이야기해 줘!", "stepLabel": "외형", "noteQuestion": "어떤 집이야?" },
    { "ask": "이제 집에 넣을 특별한 기능을 정해 볼까?\n어떤 신기한 게 있으면 좋겠어?", "stepLabel": "특별한 기능", "noteQuestion": "어떤 신기한 게 있어?" },
    { "ask": "이 집에서 뭘 하고 싶어?", "stepLabel": "하고 싶은 일", "noteQuestion": "이 집에서 뭘 하고 싶어?" }
  ]
}$json$::jsonb
 where exists (select 1 from public.story where id = 'HG')
on conflict (activity, story_id) where story_id is not null do nothing;

insert into public.activity_content (activity, story_id, content)
select 'PICK', 'HG', $json${
  "cards": {
    "REPORTER": { "title": "꼬마 기자단", "lines": ["동화 속 친구에게 숨은", "이야기를 물어봐요"] },
    "AUTHOR": { "title": "오늘은 내가 동화작가", "lines": ["이야기를 바꾸고", "뒷이야기를 만들어요"] },
    "ROBOT": { "title": "나만의 집 짓기", "lines": ["과자집처럼 신기한", "나만의 집을 지어요"] }
  }
}$json$::jsonb
 where exists (select 1 from public.story where id = 'HG')
on conflict (activity, story_id) where story_id is not null do nothing;

insert into public.credential_template (job, kind, story_id, content)
select 'ROBOT', 'LICENSE', 'HG', $json${
  "screenTitle": "꿈의 집 건축가 자격증이 나왔어!",
  "cardTitle": "꿈의 집 건축가 자격증",
  "brand": "Q-STORY DREAM HOUSE",
  "fields": [
    { "label": "이름", "value": "{owner}" },
    { "label": "지은 집", "value": "{workTitle}" },
    { "label": "발급", "value": "큐스토리 꿈의 집 공방" }
  ]
}$json$::jsonb
 where exists (select 1 from public.story where id = 'HG')
on conflict do nothing;
