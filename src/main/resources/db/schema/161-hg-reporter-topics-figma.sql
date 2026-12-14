-- 12-15 헨젤과 그레텔 꼬마 기자단을 피그마(02 취재 주제 고르기 1896:3045, 03 헨젤/그레텔 고르기 1896:2027)에 맞춘다.
-- 1) 취재거리를 AI가 매번 만들던 것을 기획이 정한 세 장으로 고정한다(아버지 · 마녀 · 헨젤과 그레텔).
--    세 번째 카드는 인물이 둘이다(guestIds). 화면은 이 카드를 고르면 둘 중 누구를 인터뷰할지 한 번 더 묻는다.
-- 2) 아버지와 마녀도 인터뷰할 수 있게 주인공(115)으로 둔다. 인물 소개(117)는 피그마 글로 맞춘다.
-- 3) 헨젤 · 그레텔 인터뷰 답이 책과 달랐다("할머니가 부엌 문 안에 가두고", "그레텔을 구하고").
--    둘 다 과자집에서 일어난 일을 몰라서 지어냈다. 책(HG-F04 · F05)대로 아는 일을 넣는다.
--    마녀 정체가 드러나는 장면도 책과 같은 F04로 고친다(예전 F06).
-- 이야기 묶음(FE content/stories/hansel-gretel cast.yaml · personas.yaml)에도 같은 값이 있다.

insert into public.activity_content (activity, story_id, content)
select 'REPORTER', 'HG', '{}'::jsonb
where exists (select 1 from public.story where id = 'HG')
  and not exists (select 1 from public.activity_content where activity = 'REPORTER' and story_id = 'HG');

update public.activity_content
set content = content || jsonb_build_object('topics', $json$[
  {
    "key": "hg-father",
    "guestId": "HG-SPK-FATHER",
    "title": "남매를 찾아다닌 이야기",
    "description": "헨젤과 그레텔이 숲에 있을 때 아버지는 무엇을 하고 있었을까?",
    "opening": "아이들이 숲에서 돌아오지 않던 밤, 나는 등불을 들고 숲을 헤맸단다. 그때 이야기가 궁금하니? 무엇이든 물어보렴."
  },
  {
    "key": "hg-witch",
    "guestId": "HG-SPK-WITCH",
    "title": "마녀와 과자집의 비밀",
    "description": "마녀는 왜 과자집에 살고 있었을까? 그 뒤에는 무슨 일이 있었을까?",
    "opening": "흠, 기자가 내 과자집까지 찾아왔구나. 과자집 이야기가 궁금하니? 궁금한 걸 물어봐라."
  },
  {
    "key": "hg-siblings",
    "guestIds": ["HG-SPK-HANSEL", "HG-SPK-GRETEL"],
    "guestName": "헨젤과 그레텔",
    "title": "헨젤과 그레텔의 진짜 마음",
    "description": "그 신기하고 힘들었던 모험에서 두 친구는 어떤 생각을 했을까?"
  }
]$json$::jsonb),
    updated_at = now()
where activity = 'REPORTER' and story_id = 'HG' and not content ? 'topics';

update public.story_cast set main_character = true
where speaker_id in ('HG-SPK-FATHER', 'HG-SPK-WITCH');

update public.story_cast set intro = '등불을 들고 남매를 찾아다닌 아버지' where speaker_id = 'HG-SPK-FATHER';
update public.story_cast set intro = '과자집에 살던 마녀' where speaker_id = 'HG-SPK-WITCH';
update public.story_cast set intro = '돌과 빵으로 길을 표시한 오빠' where speaker_id = 'HG-SPK-HANSEL';
update public.story_cast set intro = '두 열쇠로 오빠를 구한 동생' where speaker_id = 'HG-SPK-GRETEL';

update public.story_persona
set knowledge_knows = $json$[
  "숲에 두 번 남겨졌다는 것",
  "하얀 돌과 빵 조각으로 길을 표시한 계획",
  "과자집 할머니가 마녀였고, 마녀가 자기를 은색 열쇠로 쇠창살 안에 가두고 부엌 문은 검은 열쇠로 잠갔다는 것(F04 이후)",
  "그레텔이 마녀 몰래 열쇠고리를 가져와 은색 열쇠로 쇠창살 문을 열어 자기를 구해 줬다는 것(F05 이후)",
  "둘이 부엌 문을 밖에서 잠가 마녀를 부엌에 남기고 빠져나왔다는 것(F05 이후)"
]$json$::jsonb,
    knowledge_does_not_know = $json$["할머니가 아이들을 붙잡아 일을 시키는 마녀라는 사실(F04 이전)", "하얀 새가 왜 돌아보는지"]$json$::jsonb,
    knowledge_never_reveals_first = $json$["할머니의 정체(F04 이전)", "열쇠를 가져올 방법을 정답처럼 먼저 말하기"]$json$::jsonb
where story_id = 'HG' and cast_tag = 'HANSEL';

update public.story_persona
set knowledge_knows = $json$[
  "숲에 두 번 남겨졌다는 것",
  "하얀 돌과 빵 조각으로 길을 표시한 계획",
  "은색 열쇠는 쇠창살 문·검은 열쇠는 부엌 문을 연다는 것(F04 이후)",
  "마녀가 오빠를 쇠창살 안에 가뒀고, 자기가 마녀 몰래 열쇠고리를 가져와 오빠를 구했다는 것(F05 이후)",
  "둘이 부엌 문을 밖에서 잠가 마녀를 부엌에 남기고 빠져나왔다는 것(F05 이후)"
]$json$::jsonb,
    knowledge_does_not_know = $json$["할머니가 아이들을 붙잡아 일을 시키는 마녀라는 사실(F04 이전)", "하얀 새가 왜 돌아보는지"]$json$::jsonb,
    knowledge_never_reveals_first = $json$["할머니의 정체(F04 이전)", "열쇠를 가져올 방법을 정답처럼 먼저 말하기"]$json$::jsonb
where story_id = 'HG' and cast_tag = 'GRETEL';
