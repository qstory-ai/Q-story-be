-- 화면 코드에 박혀 있던 안내 글을 DB로 옮긴다.
--
-- 1. 활동 문구(activity_content, 108)
--    독서 전 활동(PRE_READING)을 새로 받는다.
--    로봇 · 동화 작가 · 꼬마 기자 기본 행을 지금 화면이 실제로 읽는 키로 바꾼다.
--    108에 넣었던 키는 화면 구조가 바뀌면서 대부분 읽히지 않았다. 값은 지금 화면 문구와 같다.
--    버튼 · 로딩 · 오류 글은 DB를 못 읽을 때도 나와야 해서 화면 코드에 남긴다.
--
-- 2. 체험 후기 설문 문항(completion_survey_form)
--    문항 글과 선택지를 버전별로 둔다. active인 버전 하나를 화면이 받아서 그린다.
--    제출 때 그 버전 번호를 같이 보내고, 서버는 그 버전의 선택지로 답을 검사한다.
--    문항을 바꿀 때는 기존 행을 고치지 말고 새 버전을 넣은 뒤 active를 옮긴다. 이미 쌓인 답과 비교할 수 있어야 하기 때문이다.
--    문항 개수와 순서(1~15번)와 답이 들어갈 칸은 코드가 정한다. DB는 글과 선택지만 바꾼다.

alter table public.activity_content drop constraint if exists activity_content_activity_check;
alter table public.activity_content add constraint activity_content_activity_check
    check (activity in ('COMMON', 'PICK', 'PRE_READING', 'REPORTER', 'AUTHOR', 'ROBOT'));

insert into public.activity_content (activity, story_id, content) values
('PRE_READING', null, $json${
  "introTitle": "책 읽기 전 활동",
  "introGuide": "표지를 보고 어떤 이야기가 펼쳐질지 상상해 볼까요?",
  "closing1": "동화 속에서는\n어떤 이야기가 펼쳐질까?",
  "closing2": "한 번 만나러 가보자!",
  "doneTitle": "책 읽기 전 활동 완료",
  "doneGuide": "표지를 보고 어떤 이야기가 펼쳐질지 상상해 볼까요?"
}$json$::jsonb)
on conflict do nothing;

update public.activity_content set updated_at = now(), content = $json${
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
  "thoughtLabel": "{designer}의 생각",
  "reviewChipText": "네 생각을 확인해 줘!",
  "noteTitle": "{designer}의 로봇 설계 노트",
  "sheetBrand": "Q-STORY ROBOT LAB",
  "sheetIssue": "나만의 로봇 활동지 · 1호",
  "sheetTitle": "나만의 로봇 활동지",
  "sheetSubtitle": "내 생각으로 설계한 로봇 친구를 소개해요!",
  "sheetQuote": "{buddy} 같은 로봇 친구",
  "sheetDesigner": "설계 · {designer}",
  "sheetNameBand": "로봇 이름",
  "sheetNumberBand": "1호 로봇",
  "sheetCaption": "로봇 예시 그림 · 내가 상상한 모습은 설계 노트에 담았어요",
  "sheetIntroLabel": "내가 상상한 생김새",
  "sheetJobLabel": "이런 일을 해요",
  "sheetReasonLabel": "이 로봇을 만든 이유",
  "confirmText": "로봇이 완성됐어!\n바꾸고 싶은 곳이 있어?",
  "doneTitle": "나만의 로봇 완성!",
  "doneText": "{designer}의 로봇 활동지와 자격증이 완성됐어!",
  "questions": [
    { "ask": "네 로봇은 어떻게 생겼으면 좋겠어?\n모양이나 색깔을 자유롭게 이야기해 줘!", "stepLabel": "생김새", "noteQuestion": "어떻게 생겼으면 좋겠어?" },
    { "ask": "이제 로봇이 할 일을 정해 볼까?\n이 로봇이 어떤 일을 했으면 좋겠어?", "stepLabel": "하는 일", "noteQuestion": "어떤 일을 했으면 좋겠어?" },
    { "ask": "왜 로봇이 그런 일을 했으면 좋겠어?", "stepLabel": "이유", "noteQuestion": "왜 그런 일을 했으면 해?" }
  ]
}$json$::jsonb
 where activity = 'ROBOT' and story_id is null;

update public.activity_content set updated_at = now(), content = $json${
  "title": "오늘은 내가 동화작가!",
  "owner": "{name} 작가",
  "ownerGroup": "우리 작가",
  "ownerSolo": "꼬마 작가",
  "introLabel": "큐돌이의 부탁",
  "introText": "「{title}」 다음에는 어떤 일이 생길까? 네 생각으로 새 장면을 만들어 보자!",
  "chooseLabel": "어디서 이야기를 이어 볼까?",
  "endingLabel": "이야기의 마지막 뒤",
  "themeLabel": "어떤 이야기를 만들까?",
  "themes": ["새로운 모험", "다른 결말", "새로운 친구", "자유롭게 상상하기"],
  "topic": "{scene} 뒤 · {theme}",
  "thoughtLabel": "{owner}의 생각",
  "notesTitle": "{owner}의 생각 노트",
  "generating": "네 생각으로 새 이야기를 만들고 있어…",
  "workLabel": "{owner}의 작품",
  "doneTitle": "{owner}, 멋진 활동이었어!",
  "doneReady": "네 작품이 완성됐어! 결과를 내려받아 간직할 수 있어.",
  "doneSaving": "네 작품을 저장하고 있어…",
  "doneSaved": "네 작품을 저장했어. 다음에 이 활동에서 다시 볼 수 있어."
}$json$::jsonb
 where activity = 'AUTHOR' and story_id is null;

update public.activity_content set updated_at = now(), content = $json${
  "requestEyebrow": "큐돌이 편집장의 특별 취재 요청!",
  "requestText": "「{title}」 속 친구들을\n직접 만나 취재해 줄래?",
  "requestTag": "특별 취재",
  "finishEyebrow": "기자의 생각 한마디",
  "finishText": "취재를 마칠까?",
  "thoughtEyebrow": "기자의 생각 한마디",
  "thoughtAsk": "{guest:을/를} 만나 보니 어떤 생각이 들었어?\n기사에 넣을 한마디를 들려줘!",
  "thoughtConfirm": "그 생각도 기사에 넣을까?\n고쳐 써도 좋아.",
  "hintEyebrow": "큐돌이 편집장의 힌트",
  "hintText": "이렇게 물어봐도 좋아!",
  "whoTitle": "누구를 인터뷰할까?",
  "whoCta": "{guest} 만나러 가기",
  "whoDescription": "「{title}」 속 친구",
  "greeting": "안녕! 나는 {guest:이야/야}.\n궁금한 건 뭐든 물어봐!",
  "questionLabel": "{reporter}의 질문",
  "noteTitle": "{reporter}의 취재 노트",
  "writingTitle": "기사를 만들고 있어!",
  "writingGuide": "큐돌이 편집장이 {reporter}의 취재 노트를 신문으로 옮기는 중이야",
  "writingSteps": ["취재 노트 정리", "제목 짓기", "신문 꾸미기"],
  "paperMasthead": "큐스토리 어린이신문",
  "paperSubtitle": "궁금한 이야기를 직접 물어보고 발견해요!",
  "paperEdition": "《{title}》 특별호",
  "paperBand": "1면 · 특별 취재",
  "paperInterviewHead": "{reporter} 기자가 {guest}에게 물어봤어요!",
  "paperThoughtLabel": "기자의 생각 한마디",
  "paperFooter": "내가 직접 질문하고 완성한 신문",
  "doneTitle": "취재 완료!",
  "doneReady": "{reporter}의 신문이 완성됐어!",
  "doneSaving": "{reporter}의 신문을 저장하고 있어…",
  "doneSaved": "{reporter}의 신문이 서재에 저장됐어. 엄마 아빠에게도 보여 줄게!"
}$json$::jsonb
 where activity = 'REPORTER' and story_id is null;

-- 「나 대신 좀 자 줘!」 로봇 활동지의 인용 글은 책 제목으로 바꾼다. 이야기별 행이 문구를 덮어쓰는 예시이기도 하다.
insert into public.activity_content (activity, story_id, content)
select 'ROBOT', 'SLEEP', '{"sheetQuote": "나 대신 좀 자 줘!"}'::jsonb
 where exists (select 1 from public.story where id = 'SLEEP')
on conflict do nothing;

create table if not exists public.completion_survey_form (
    version integer primary key,
    active boolean not null default false,
    content jsonb not null,
    created_at timestamptz not null default now()
);
create unique index if not exists completion_survey_form_active_uq on public.completion_survey_form (active) where active;
alter table public.completion_survey_form enable row level security;

-- 어느 문항 버전으로 받은 답인지. 이 칼럼이 생기기 전 답과 예전 앱이 보낸 답은 null이다(코드에 있던 문항 = 1번 버전).
alter table public.completion_surveys add column if not exists form_version integer;

-- 1번 버전은 지금 화면 문항 그대로다. 선택지 글은 답으로 그대로 저장되므로 칼럼 길이(나이 20자, 나머지 100자)를 넘으면 안 된다.
insert into public.completion_survey_form (version, active, content) values
(1, true, $json${
  "steps": [
    { "title": "아이는 어떻게 참여했나요?", "intro": "정답은 없어요. 옆에서 보신 아이의 실제 반응만 알려 주세요." },
    { "title": "체험하는 동안은 어땠나요?" },
    { "title": "좋았던 점과 아쉬운 점" },
    { "title": "한 줄 후기와 체험단", "intro": "한 줄 후기와 연락처는 남기지 않아도 돼요. 가족 체험단을 신청하면 다음 두 동화를 정식 공개 전에 아이와 무료로 먼저 체험할 수 있어요." }
  ],
  "questions": {
    "childAgeBand": {
      "label": "함께 체험한 아이는 몇 살인가요?",
      "options": ["5세 이하", "6세", "7세", "8세", "9세", "10세 이상"],
      "error": "아이 나이를 골라 주세요."
    },
    "childEngagement": {
      "label": "아이의 몰입도는 어땠나요?",
      "minLabel": "금방 다른 곳으로 관심이 갔어요",
      "maxLabel": "끝까지 집중했어요",
      "error": "몰입도를 골라 주세요."
    },
    "inputUnderstanding": {
      "label": "아이는 자기 말이 이야기에 반영된 것을 어떻게 받아들였나요?",
      "options": [
        "아이가 먼저 “내가 말해서 바뀌었어”라고 표현했어요",
        "말로 표현하지는 않았지만 달라진 장면에 반응했어요",
        "부모가 설명해 주자 이해했어요",
        "알아차리지 못한 것 같아요",
        "잘 모르겠어요"
      ],
      "error": "아이의 반응을 골라 주세요."
    },
    "helpNeeded": {
      "label": "아이가 답할 때 어느 정도 도움이 필요했나요?",
      "options": ["거의 혼자 듣고 답했어요", "가끔 질문을 다시 설명해 줬어요", "여러 번 부모가 답변을 도와줬어요", "아이가 직접 답하기 어려워했어요"],
      "error": "도움 정도를 골라 주세요."
    },
    "childReactions": {
      "label": "체험 중 아이가 보인 반응",
      "options": ["질문하거나 자기 생각을 말했어요", "다음 장면을 예상했어요", "선택한 이유를 설명했어요", "부모에게 다시 물어봤어요", "다시 해보고 싶다고 했어요", "특별한 반응은 없었어요"],
      "error": "아이가 보인 반응을 골라 주세요."
    },
    "disruptions": {
      "label": "불편하거나 흐름이 끊긴 순간이 있었나요?",
      "options": [
        "질문에 언제, 어떻게 답해야 할지 헷갈렸어요",
        "아이의 말을 잘 알아듣지 못했어요",
        "다음 장면을 기다리는 시간이 길었어요",
        "이야기의 길이나 전개가 아이와 맞지 않았어요",
        "버튼이나 화면 조작이 어려웠어요",
        "소리 또는 음성 재생에 문제가 있었어요",
        "기술 오류로 체험이 중단됐어요",
        "특별히 불편한 점은 없었어요"
      ],
      "error": "불편했던 점을 골라 주세요."
    },
    "reportHelpfulness": {
      "label": "보호자 리포트가 아이와 대화를 이어가는 데 얼마나 도움이 되었나요?",
      "minLabel": "전혀 도움이 되지 않았어요",
      "maxLabel": "매우 도움이 되었어요",
      "error": "도움 정도를 골라 주세요."
    },
    "bestAspect": {
      "label": "같이 체험하면서 가장 좋았던 점은 무엇인가요?",
      "options": [
        "아이가 동화에 몰입해 재미있게 읽을 수 있었던 점",
        "아이가 이야기를 보며 궁금한 점이나 생각을 꺼낸 점",
        "아이의 질문과 생각에 맞춰 이야기를 이어갈 수 있었던 점",
        "아이의 말과 선택을 통해 아이를 더 잘 이해할 수 있었던 점",
        "아이와 자연스럽게 대화를 나누는 시간이 생긴 점",
        "특별히 좋다고 느낀 점은 없었어요"
      ],
      "error": "가장 좋았던 점을 골라 주세요."
    },
    "topPriority": {
      "label": "가장 먼저 고쳤으면 하는 점 한 가지",
      "placeholder": "예: 질문에 답을 기다리는 시간이 길었어요"
    },
    "retryInterest": {
      "label": "다음 동화가 나오면 아이와 다시 체험하고 싶으신가요?",
      "options": ["나오면 꼭 다시 체험하고 싶어요", "아마 다시 체험할 것 같아요", "아직 잘 모르겠어요", "아마 다시 체험하지 않을 것 같아요", "다시 체험할 생각이 없어요"],
      "error": "다시 체험할 생각이 있는지 골라 주세요."
    },
    "oneLineReview": {
      "label": "다른 부모님께 Q-Story를 한 문장으로 소개한다면?",
      "placeholder": "예: 아이가 직접 질문하며 참여하는 동화예요"
    },
    "reviewUsageConsent": {
      "label": "한 줄 후기를 어떻게 써도 될까요?",
      "options": ["아이 나이대와 함께 익명으로 공개해도 괜찮아요", "Q-Story 내부 개선에만 사용해 주세요", "한 줄 후기를 작성하지 않았어요"],
      "error": "후기를 써도 되는지 골라 주세요."
    },
    "wantsNextStories": {
      "label": "다음 두 동화를 먼저 체험해 보고 싶으신가요?",
      "options": ["네, 안내받을 연락처를 남길게요", "이번에는 괜찮아요"],
      "error": "체험단 신청 여부를 골라 주세요."
    },
    "contact": {
      "label": "체험단 안내를 받을 이메일 또는 휴대전화 번호",
      "placeholder": "parent@example.com 또는 010-0000-0000"
    },
    "contactConsent": {
      "label": "연락처를 남겼다면, 체험 안내를 위해 연락처를 수집·이용하는 데 동의하시나요? (안내가 끝나면 파기해요)",
      "options": ["동의합니다", "연락처를 남기지 않았습니다"],
      "error": "동의 여부를 골라 주세요."
    }
  }
}$json$::jsonb)
on conflict do nothing;
