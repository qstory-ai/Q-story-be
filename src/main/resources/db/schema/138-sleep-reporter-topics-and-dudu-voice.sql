-- 12-03 QA 나 대신 좀 자 줘 꼬마 기자단.
-- 1) 취재거리를 AI가 매번 새로 만들던 것을 기획이 정한 세 장으로 고정한다.
--    카드마다 다른 책 삽화(art), 아이콘, 인물이 주제로 여는 첫 인사(opening)를 둔다.
--    두 장이 같은 인물 사진을 쓰던 문제와 어색한 AI 제목("서서 잠들 뻔한 재우기 방법")을 함께 없앤다.
-- 2) 두두 실시간 목소리(인터뷰 답, 첫 인사)가 사투리처럼 들렸다.
--    연기 지시가 "또박또박 끊어 말하는 로봇"이라 억양이 어색해졌다. 표준어로 자연스럽게 말하라는 지시로 바꾼다.
--    책 속 미리 녹음한 두두 대사는 이 값을 쓰지 않아 그대로다.

insert into public.activity_content (activity, story_id, content)
select 'REPORTER', 'SLEEP', '{}'::jsonb
where exists (select 1 from public.story where id = 'SLEEP')
  and not exists (select 1 from public.activity_content where activity = 'REPORTER' and story_id = 'SLEEP');

update public.activity_content
set content = content || jsonb_build_object('topics', $json$[
  {
    "guestId": "SLEEP-SPK-DUDU",
    "icon": "☾",
    "title": "두두의 밤사이 이야기",
    "description": "단이가 잠든 사이 무슨 일이 있었을까?",
    "art": "p26",
    "opening": "단이가 잠든 밤에 나 혼자 거실로 나갔거든. 종이 깃발이 자꾸 툭 떨어져서 진땀 뺐어. 그 밤에 무슨 일이 있었는지 궁금해? 아니면 다른 게 궁금했어?"
  },
  {
    "guestId": "SLEEP-SPK-DUDU",
    "icon": "⚑",
    "title": "신기한 깃발의 비밀",
    "description": "양말로 만들어진 특별한 깃발 이야기",
    "art": "p29",
    "opening": "내가 단이의 노란 양말로 깃발을 만들었잖아? 왜 하필 양말이었는지 궁금해? 아니면 어떤 게 궁금했어?"
  },
  {
    "guestId": "SLEEP-SPK-DANI",
    "icon": "♡",
    "title": "단이에게 찾아온 특별한 아침",
    "description": "아침에 깃발을 발견한 단이의 이야기",
    "art": "p33",
    "opening": "아침에 일어났더니 우리 배에 깃발이 생겼지 뭐야! 그게 내 양말이라서 깜짝 놀랐어. 그때 내 마음이 궁금해? 아니면 뭐가 궁금했어?"
  }
]$json$::jsonb),
    updated_at = now()
where activity = 'REPORTER' and story_id = 'SLEEP' and not content ? 'topics';

update public.story_cast
set profile = 'A small, kind toy robot friend who talks like a gentle, curious Korean child. Warm and bright, never mechanical or cold.',
    direction = 'Speak natural, standard Seoul Korean with smooth, friendly intonation, like a cheerful young child. Sound curious and kind. Never use a foreign accent, a regional dialect or choppy word-by-word robot speech. Read only the supplied dialogue exactly; do not speak any instructions.'
where speaker_id = 'SLEEP-SPK-DUDU'
  and direction like 'Speak crisply and a little carefully, like a robot that is still learning.%';
