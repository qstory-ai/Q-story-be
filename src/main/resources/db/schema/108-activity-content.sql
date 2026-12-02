-- 독서 후 활동 화면에 나오는 활동 문구(큐돌이 대사, 안내, 질문 주제, 활동 카드, 단계 이름, 활동지와 자격증 글, 섬 선택지)를
-- 코드 대신 DB에 둔다. 배포 없이 문구를 바꾸고, 이야기마다 다른 문구를 쓸 수 있게 하기 위해서다.
--
-- 한 행은 (활동, 이야기) 한 쌍의 문구 묶음이다.
--   story_id가 null이면 모든 이야기의 기본 문구다.
--   story_id가 있으면 그 이야기에서만 기본 문구 위에 덮어쓴다. 객체는 키 단위로 합치고, 배열과 글은 통째로 바꾼다.
-- activity는 활동 이름 또는 COMMON(모든 활동이 같이 쓰는 이야기 변수)과 PICK(독서 후 활동 고르기 화면)이다.
--
-- 글 안의 {이름}은 화면이 채우는 변수다. {buddy:을/를}처럼 쓰면 앞 낱말 받침에 맞춰 조사를 고른다.
--   COMMON.vars: buddy(이야기 속 로봇 친구), hero(주인공). 이야기별 행에서 실제 이름으로 바꾼다.
--   그 밖의 변수(designer, owner, name, title 등)는 화면이 아이 이름과 이야기 정보로 채운다.
-- 버튼 같은 공통 UI 글과 네트워크 오류 문구는 화면 코드에 남는다. 화면은 DB 값이 없거나 형식이 다르면 코드의 기본 문구를 쓴다.
create table if not exists public.activity_content (
    id uuid primary key default gen_random_uuid(),
    activity varchar(32) not null check (activity in ('COMMON', 'PICK', 'REPORTER', 'AUTHOR', 'ROBOT')),
    story_id varchar(255) references public.story(id) on delete cascade,
    content jsonb not null,
    updated_at timestamptz not null default now()
);
create unique index if not exists activity_content_default_uq on public.activity_content (activity) where story_id is null;
create unique index if not exists activity_content_story_uq on public.activity_content (activity, story_id) where story_id is not null;
alter table public.activity_content enable row level security;

insert into public.activity_content (activity, story_id, content) values
('COMMON', null, $json${
  "vars": { "buddy": "로봇 친구", "hero": "주인공" }
}$json$::jsonb),

('PICK', null, $json${
  "doneTitle": "책 읽기 완료!",
  "doneCta": "독후활동 하러 가기",
  "pickTitle": "책 읽은 후 활동",
  "pickSubtitle": "오늘은 어떤 활동을 해볼까?",
  "reporterCta": "꼬마 기자단 시작하기",
  "cards": {
    "REPORTER": { "title": "꼬마 기자단", "lines": ["{buddy:을/를} 인터뷰하고", "나만의 신문을 만들어요"] },
    "AUTHOR": { "title": "오늘은 내가 동화작가", "lines": ["내 생각으로", "새로운 장면을 만들어요"] },
    "ROBOT": { "title": "나만의 로봇 만들기", "lines": ["{buddy} 같은 로봇 친구를", "상상해서 만들어요"] }
  }
}$json$::jsonb),

('ROBOT', null, $json${
  "introHeading": "큐돌이의 특별 부탁!",
  "introText": "{hero}의 옆에 있는 로봇 \"{buddy}\"처럼 {subject} 나만의 로봇을 만들어보고 싶지 않아?",
  "introSubjectNamed": "{name:이/}도",
  "introSubjectGroup": "친구들도",
  "introSubjectSolo": "너도",
  "labTag": "로봇 연구소",
  "designerNamed": "{name} 박사",
  "designerGroup": "우리",
  "designerSolo": "나",
  "robotName": "{designer}의 로봇",
  "designing": "설계 중",
  "blueprint": "설계도",
  "note": "설계 노트",
  "thoughtLabel": "{designer}의 생각",
  "reviewChipLabel": "설계 노트",
  "reviewChipText": "네 생각을 확인해 줘!",
  "noteTitle": "{designer}의 로봇 설계 노트",
  "noteDone": "설계 완료",
  "build": "로봇 만들기",
  "generatingTitle": "로봇을 만들고 있어!",
  "generatingText": "큐돌이가 {designer}의 설계 노트로 로봇을 만드는 중이야",
  "stepNotes": "설계 노트 정리",
  "stepPicture": "로봇 그리기",
  "stepSheet": "활동지 꾸미기",
  "resultTitle": "완성된 로봇을 확인해요",
  "resultNoPicture": "그림은 완성되면 여기에 나타나.",
  "blueprintBrand": "ROBOT BLUEPRINT",
  "blueprintReason": "만든 이유",
  "blueprintDesigner": "설계자",
  "blueprintDate": "날짜",
  "blueprintStamp": "Q-LAB\n승인",
  "sheetBrand": "Q-STORY ROBOT LAB",
  "sheetRead": "활동지 읽어줘",
  "sheetDone": "다 만들었어",
  "confirmText": "로봇이 완성됐어!\n바꾸고 싶은 곳이 있어?",
  "keep": "이대로 좋아!",
  "fix": "말로 고칠래",
  "certTitle": "로봇공학자 자격증이 나왔어!",
  "certName": "로봇공학자 자격증",
  "certStamp": "합격",
  "certReceive": "자격증 받기",
  "certLabelName": "이름",
  "certLabelRobot": "만든 로봇",
  "certLabelIssuer": "발급",
  "certIssuer": "큐스토리 로봇 연구소",
  "doneTitle": "나만의 로봇 완성!",
  "doneText": "{designer}의 로봇 활동지와 자격증이 서재에 저장됐어. 엄마 아빠에게도 보여 줄게!",
  "questions": [
    { "topic": "APPEARANCE", "ask": "네 로봇은 어떻게 생겼으면 좋겠어?\n모양이나 색깔을 자유롭게 이야기해 줘!", "stepLabel": "생김새", "noteQuestion": "어떻게 생겼으면 좋겠어?" },
    { "topic": "JOB", "ask": "이제 로봇이 할 일을 정해 볼까?\n이 로봇이 어떤 일을 했으면 좋겠어?", "stepLabel": "하는 일", "noteQuestion": "어떤 일을 했으면 좋겠어?" },
    { "topic": "REASON", "ask": "왜 로봇이 그런 일을 했으면 좋겠어?", "stepLabel": "이유", "noteQuestion": "왜 그런 일을 했으면 해?" }
  ]
}$json$::jsonb),

('AUTHOR', null, $json${
  "introEyebrow": "큐돌이의 특별 부탁!",
  "introTag": "새 이야기",
  "introText": "{who}의 다음 이야기,\n네가 작가가 되어 이어 줄래?",
  "heroesFallback": "주인공들",
  "planTitle": "오늘은 두 장면을 만들 거야!",
  "planSubtitle": "첫 장면은 가볍게, 섬 모험은 마음껏 상상해 보자!",
  "planFirst": "첫 번째",
  "planSecond": "두 번째",
  "planRecallTitle": "책 읽을 때 한 생각",
  "planRecallLines": ["내가 떠올린 생각으로", "가볍게 만들어요"],
  "planRecallLinesChapter": ["{chapter}장에서 말한 생각으로", "가볍게 만들어요"],
  "planIslandTitle": "새로운 섬 모험",
  "planIslandLines": ["{who}의 다음 모험을", "마음껏 상상해요"],
  "planCta": "첫 번째 장면 만들기",
  "recallEyebrow": "책 읽을 때 한 생각",
  "recallText": "{where} “{said}”\n라고 했지? 그걸로 새 장면을 만들어 볼까?",
  "recallWhere": "책 읽을 때",
  "recallWhereChapter": "{chapter}장에서",
  "recallAsk": "이야기 속에 들어갈 새 장면,\n어떤 일이 생기면 좋을까?",
  "recallAskScene": "「{scene}」 다음에 들어갈 새 장면,\n어떤 일이 생기면 좋을까?",
  "recallYes": "좋아, 이걸로!",
  "recallRetry": "다시 말할래",
  "sceneDoneEyebrow": "첫 번째 장면 완성!",
  "sceneDoneTag": "장면 1 ✓",
  "sceneDoneText": "첫 번째 장면 이야기를 다 들었어!\n이제 {who}, 어떤 섬으로 떠나 볼까?",
  "sceneDoneCta": "섬 고르러 가기",
  "islandTitle": "어떤 섬으로 떠나 볼까?",
  "islandSubtitle": "{who}의 다음 모험, 어떤 섬이 좋을지 골라 봐!",
  "speakFreely": "내 마음대로 말할래",
  "owner": "{name} 작가",
  "thoughtLabel": "{owner}의 생각",
  "notes": "이야기 노트",
  "notesTitle": "{owner}의 이야기 노트",
  "notesCount": "장면 {count}개",
  "sceneChip": "장면 {number}",
  "writing": "● 이야기 쓰는 중",
  "fixing": "● 고치는 중",
  "fixChip": "고치는 중",
  "fixQuestion": "어디를 바꾸고 싶어?\n말해 주면 큐돌이가 다시 그려 줄게!",
  "generatingTitle": "새 장면을 그리고 있어!",
  "generatingCaption": "큐돌이가 {owner}의 이야기 노트로 새 장면을 그리는 중이야",
  "stepStory": "이야기 정리",
  "stepPicture": "그림 그리기",
  "stepVoice": "목소리 넣기",
  "madeTitle": "새 장면이 생겼어!",
  "madeSubtitle": "반짝이는 장면을 눌러서 내가 만든 동화를 봐!",
  "madeCta": "새 장면 보러 가기",
  "viewChip": "새로운 장면",
  "viewLike": "마음에 들어!",
  "viewFix": "고칠래",
  "celebrateTitle": "나만의 동화 완성!",
  "celebrateCaption": "{owner:이/가} 만든 새 장면 {count}개가 서재에 저장됐어. 엄마 아빠에게도 보여 줄게!",
  "celebrateCta": "자격증 받기",
  "certTitle": "동화 작가 자격증이 나왔어!",
  "certName": "동화 작가 자격증",
  "certLabelName": "이름",
  "certLabelWork": "첫 작품",
  "certLabelIssuer": "발급",
  "certIssuer": "큐스토리 동화연구소",
  "certStamp": "합격",
  "islands": [
    { "id": "cookie", "title": "과자 섬", "lines": ["달콤한 과자로", "만들어진 섬"], "icon": "icon-cookie.svg" },
    { "id": "dino", "title": "공룡 섬", "lines": ["아기 공룡들이", "뛰어노는 섬"], "icon": "icon-dino.svg" },
    { "id": "star", "title": "별빛 섬", "lines": ["밤마다 별이", "내려오는 섬"], "icon": "icon-star.svg" }
  ]
}$json$::jsonb),

('REPORTER', null, $json${
  "title": "오늘은 내가 꼬마 기자!",
  "owner": "{name} 기자",
  "doneTitle": "{owner}, 멋진 활동이었어!",
  "introLabel": "큐돌이의 부탁",
  "introText": "「{title}」 속 친구에게 궁금한 것을 물어보고, 우리만의 신문을 만들어 볼까?",
  "introCta": "취재할래!",
  "chooseLabel": "{owner}의 취재 수첩 · 누구에게 물어볼까?",
  "chooseCta": "인터뷰 시작하기",
  "topic": "{guest} 인터뷰",
  "guestFallback": "등장인물",
  "findingQuestion": "네 생각과 이어지는 이야깃거리를 찾고 있어…",
  "childLabel": "{owner}의 질문",
  "notesCta": "취재 노트 보기",
  "moreCta": "더 물어보기",
  "notesTitle": "{owner}의 취재 노트",
  "thoughtLabel": "기자의 생각 한마디",
  "thoughtHint": "이 인터뷰를 하고 어떤 생각이 들었어? 신문에 같이 실어 줄게.",
  "makeCta": "신문 만들기",
  "generating": "취재 내용을 정리해 신문을 만들고 있어…",
  "workLabel": "{owner}의 신문",
  "readCta": "신문 읽어줘",
  "finishCta": "좋아! 활동 마치기",
  "badge": "꼬마 기자 활동증"
}$json$::jsonb)
on conflict do nothing;

-- 「나 대신 좀 자 줘!」의 로봇 친구와 주인공. 이야기 행이 없는 DB(빈 테스트 DB)에서는 넣지 않는다.
insert into public.activity_content (activity, story_id, content)
select 'COMMON', 'SLEEP', '{"vars": {"buddy": "두두", "hero": "단이"}}'::jsonb
 where exists (select 1 from public.story where id = 'SLEEP')
on conflict do nothing;
