-- 직업별 자격증. 꼬마 기자, 로봇공학자, 동화 작가처럼 활동마다 주는 증을 코드 대신 DB에 둔다.
-- 새 직업은 FE 아이콘 파일과 이 테이블 행만 더하면 된다(job에 check 제약을 걸지 않는다).
--
-- 1) credential_template: 자격증이 어떻게 생겼는지.
--    kind는 PASS(활동 중에 받는 증, 예: 꼬마 기자증) 또는 LICENSE(활동을 마치고 받는 자격증)다.
--    story_id가 null이면 기본 템플릿이고, 값이 있으면 그 이야기에서만 기본 위에 키 단위로 덮어쓴다(activity_content와 같다).
--    content 글 안의 {변수}와 {변수:을/를}(받침에 맞춘 조사)는 발급할 때 채운다.
--      owner(아이 이름 + 직업, 예: 아름 기자), title(책 제목), guest(인터뷰한 인물), workTitle(만든 작품 제목),
--      ordinal(몇 번째인지: 첫, 두 번째 …), count(몇 번째인지 숫자), editorComment(꼬마 기자단 편집장 한마디)
--    guide가 채운 뒤 비어 있으면 guideFallback을 쓴다. theme은 FE 색 묶음 이름이고 색 값은 FE 코드에 있다.
--    문구를 고칠 때는 version을 올린 새 행을 넣고 이전 행의 active를 false로 돌린다. 발급 기록이 어느 판인지 가리키기 때문이다.
--
-- 2) credential_issue: 누구에게 무엇을 줬는지. 발급 순간 채운 카드(rendered)를 그대로 남겨,
--    템플릿을 나중에 고쳐도 이미 받은 자격증은 받은 그대로 보인다. 서재의 자격증 모음이 이 테이블을 읽는다.
--    아이 사진은 넣지 않는다(기기 안에서만 쓴다). 탈퇴 시 user_id로 지우고, 아이 · 학생 · 작품 행이 지워지면 함께 지운다.
create table if not exists public.credential_template (
    id uuid primary key default gen_random_uuid(),
    job varchar(32) not null,
    kind varchar(16) not null check (kind in ('PASS', 'LICENSE')),
    story_id varchar(255) references public.story(id) on delete cascade,
    version int not null default 1,
    content jsonb not null,
    active boolean not null default true,
    updated_at timestamptz not null default now()
);
create unique index if not exists credential_template_default_uq
    on public.credential_template (job, kind) where story_id is null and active;
create unique index if not exists credential_template_story_uq
    on public.credential_template (job, kind, story_id) where story_id is not null and active;
alter table public.credential_template enable row level security;

create table if not exists public.credential_issue (
    id uuid primary key,
    issued_at timestamptz not null default now(),
    template_id uuid references public.credential_template(id) on delete set null,
    template_version int,
    job varchar(32) not null,
    kind varchar(16) not null,
    story_id varchar(255) not null references public.story(id) on delete cascade,
    session_id uuid,
    work_id uuid references public.activity_work(id) on delete cascade,
    user_id uuid,
    child_id uuid references public.parent_child(id) on delete cascade,
    tutor_student_id uuid references public.tutor_student(id) on delete cascade,
    rendered jsonb not null
);
create index if not exists credential_issue_user_idx on public.credential_issue (user_id, issued_at);
create index if not exists credential_issue_child_idx on public.credential_issue (child_id, issued_at);
create index if not exists credential_issue_tutor_student_idx on public.credential_issue (tutor_student_id, issued_at);
alter table public.credential_issue enable row level security;

-- 기본 템플릿. 지금 화면 문구(FE 코드)와 activity_content(108)의 자격증 글을 옮겼다.
insert into public.credential_template (job, kind, story_id, content) values
('REPORTER', 'PASS', null, $json${
  "screenTitle": "꼬마 기자증이 나왔어!",
  "cardTitle": "꼬마 기자증",
  "brand": "Q-STORY PRESS",
  "theme": "pass",
  "icon": "activity-reporter/icon-newspaper",
  "photo": "camera",
  "fields": [
    { "label": "이름", "value": "{owner}" },
    { "label": "취재 사건", "value": "「{title}」 {guest} 인터뷰" },
    { "label": "발급", "value": "큐스토리 신문사" }
  ],
  "guide": "{guest:을/를} 멋지게 인터뷰했어! 이제 진짜 꼬마 기자야.",
  "cta": "기사 쓰러 가기"
}$json$::jsonb),

('REPORTER', 'LICENSE', null, $json${
  "screenTitle": "꼬마 기자 자격증이 나왔어!",
  "cardTitle": "꼬마 기자 자격증",
  "brand": "Q-STORY PRESS",
  "theme": "license",
  "icon": "activity-reporter/icon-newspaper-cert",
  "stamp": "합격",
  "photo": "camera",
  "fields": [
    { "label": "이름", "value": "{owner}" },
    { "label": "{ordinal} 기사", "value": "{workTitle}" },
    { "label": "발급", "value": "큐스토리 어린이신문" }
  ],
  "guide": "{editorComment}",
  "guideFallback": "{owner}의 {ordinal} 기사가 자격증에 기록됐어!",
  "cta": "자격증 받기"
}$json$::jsonb),

('ROBOT', 'LICENSE', null, $json${
  "screenTitle": "로봇공학자 자격증이 나왔어!",
  "cardTitle": "로봇공학자 자격증",
  "brand": "Q-STORY ROBOT LAB",
  "theme": "license",
  "icon": "activity-robot/icon-robot",
  "stamp": "합격",
  "photo": "none",
  "fields": [
    { "label": "이름", "value": "{owner}" },
    { "label": "만든 로봇", "value": "{workTitle}" },
    { "label": "발급", "value": "큐스토리 로봇 연구소" }
  ],
  "guide": "",
  "cta": "자격증 받기"
}$json$::jsonb),

('AUTHOR', 'LICENSE', null, $json${
  "screenTitle": "동화 작가 자격증이 나왔어!",
  "cardTitle": "동화 작가 자격증",
  "brand": "Q-STORY STORY LAB",
  "theme": "license",
  "icon": "credential/icon-book",
  "stamp": "합격",
  "photo": "none",
  "fields": [
    { "label": "이름", "value": "{owner}" },
    { "label": "{ordinal} 작품", "value": "{workTitle}" },
    { "label": "발급", "value": "큐스토리 동화연구소" }
  ],
  "guide": "{owner}의 {ordinal} 작품이 자격증에 기록됐어!",
  "cta": "자격증 받기"
}$json$::jsonb)
on conflict do nothing;

-- 108에 넣었던 자격증 글은 이 테이블로 옮겼으므로 지운다. FE는 이 키를 읽은 적이 없다.
update public.activity_content
   set content = content - 'certTitle' - 'certName' - 'certStamp' - 'certReceive'
                         - 'certLabelName' - 'certLabelRobot' - 'certLabelWork' - 'certLabelIssuer' - 'certIssuer',
       updated_at = now()
 where story_id is null and activity in ('ROBOT', 'AUTHOR') and content ->> 'certName' is not null;
