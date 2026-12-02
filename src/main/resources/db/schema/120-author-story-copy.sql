-- 동화 작가 2차 시안의 책별 문구를 DB로 옮긴다.
--
-- 1. 기본 행(story_id null)
--    111에서 넣은 1차 문구가 2차 화면 기본 문구를 덮고 있었다. 2차 화면 문구로 바꾼다.
--    키 단위로 덮어쓴다(||). 이 파일에 없는 키(chooseLabel, topic 등)는 그대로 둔다.
--    themeCards는 모험 고르기 카드 목록이다. 카드마다 title, note, icon을 둔다.
--    icon은 public/kid/activity-author/icon-<icon>.svg 이름이다. 화면은 모르는 이름이면 순서대로 기본 아이콘을 쓴다.
--    카드 수는 책마다 다를 수 있다. 기본은 시안처럼 3장이다.
--    옛 화면은 themes(4개) 배열을 읽는다. 옛 화면이 깨지지 않게 themes는 건드리지 않는다.
--
-- 2. 책별 행
--    SLEEP은 시안 문구(깃발 · 섬 모험)를 그대로 쓴다. {buddy} · {hero}는 COMMON 이야기 변수로 채운다.
--    HG는 아직 활동이 열려 있지 않지만 열릴 때를 대비해 같은 키를 채운다.
--    책 행은 기본 행 위에 키 단위로 얹힌다. 배열(themeCards)은 통째로 바뀐다.

update public.activity_content set updated_at = now(), content = content || $json${
  "introLabel": "큐돌이의 특별 부탁!",
  "introText": "「{title}」의 다음 이야기,\n네가 작가가 되어 이어 줄래?",
  "overviewTitle": "오늘은 두 장면을 만들 거야!",
  "overviewText": "첫 장면은 가볍게, 새 모험은 마음껏 상상해 보자!",
  "sceneOneTitle": "내가 이은 장면",
  "sceneOneText": "책 읽을 때 한 생각으로\n가볍게 만들어요",
  "sceneTwoTitle": "새로운 모험",
  "sceneTwoText": "다음 모험을\n마음껏 상상해요",
  "sceneDoneText": "첫 번째 장면이 준비됐어!\n이제 어떤 모험을 떠나 볼까?",
  "themeLabel": "어떤 모험을 떠나 볼까?",
  "themeText": "다음 모험, 어떤 이야기가 좋을지 골라 봐!",
  "themeCta": "모험 고르러 가기",
  "themeCards": [
    {
      "title": "새로운 모험",
      "note": "처음 가 보는 곳으로\n떠나는 이야기",
      "icon": "island"
    },
    {
      "title": "다른 결말",
      "note": "이야기의 끝을\n새로 짓는 이야기",
      "icon": "star"
    },
    {
      "title": "새로운 친구",
      "note": "새 친구를\n만나는 이야기",
      "icon": "heart"
    }
  ],
  "notesTitle": "{owner}의 이야기 노트",
  "generating": "큐돌이가 {owner}의 이야기 노트로 새 장면을 그리는 중이야",
  "doneTitle": "나만의 동화 완성!",
  "doneReady": "{owner}의 동화가 완성됐어! 결과를 내려받아 간직할 수 있어.",
  "doneSaving": "{owner}의 동화를 서재에 저장하고 있어…",
  "doneSaved": "{owner}가 만든 새 장면이 서재에 저장됐어. 엄마 아빠에게도 보여 줄게!"
}$json$::jsonb
 where activity = 'AUTHOR' and story_id is null;

insert into public.activity_content (activity, story_id, content)
select 'AUTHOR', 'SLEEP', $json${
  "introText": "{buddy:과/와} {hero}의 다음 이야기,\n네가 작가가 되어 이어 줄래?",
  "overviewText": "깃발 장면은 가볍게, 섬 모험은 마음껏 상상해 보자!",
  "sceneOneTitle": "내가 만든 깃발",
  "sceneOneText": "8장에서 말한 생각으로\n가볍게 만들어요",
  "sceneTwoTitle": "새로운 섬 모험",
  "sceneTwoText": "{buddy:과/와} {hero}의 다음 모험을\n마음껏 상상해요",
  "sceneDoneText": "장갑 깃발을 단 배가 준비됐어!\n이제 어떤 섬으로 떠나 볼까?",
  "themeLabel": "어떤 섬으로 떠나 볼까?",
  "themeText": "{buddy:과/와} {hero}의 다음 모험, 어떤 섬이 좋을지 골라 봐!",
  "themeCta": "섬 고르러 가기",
  "themeCards": [
    {
      "title": "과자 섬",
      "note": "달콤한 과자로\n만들어진 섬",
      "icon": "cookie"
    },
    {
      "title": "공룡 섬",
      "note": "아기 공룡들이\n뛰어노는 섬",
      "icon": "dino"
    },
    {
      "title": "별빛 섬",
      "note": "밤마다 별이\n내려오는 섬",
      "icon": "star"
    }
  ]
}$json$::jsonb
 where exists (select 1 from public.story where id = 'SLEEP')
on conflict do nothing;

insert into public.activity_content (activity, story_id, content)
select 'AUTHOR', 'HG', $json${
  "introText": "헨젤과 그레텔의 다음 이야기,\n네가 작가가 되어 이어 줄래?",
  "overviewText": "첫 장면은 가볍게, 숲 모험은 마음껏 상상해 보자!",
  "sceneTwoTitle": "새로운 숲 모험",
  "sceneTwoText": "헨젤과 그레텔의 다음 모험을\n마음껏 상상해요",
  "sceneDoneText": "첫 번째 장면이 준비됐어!\n이제 어디로 떠나 볼까?",
  "themeLabel": "어디로 떠나 볼까?",
  "themeText": "헨젤과 그레텔의 다음 모험, 어디가 좋을지 골라 봐!",
  "themeCta": "모험 고르러 가기",
  "themeCards": [
    {
      "title": "과자 마을",
      "note": "과자로 지은 집이\n가득한 마을",
      "icon": "cookie"
    },
    {
      "title": "별빛 숲",
      "note": "밤마다 별이\n길을 밝히는 숲",
      "icon": "star"
    },
    {
      "title": "하얀 새의 섬",
      "note": "하얀 새가\n데려다주는 섬",
      "icon": "island"
    }
  ]
}$json$::jsonb
 where exists (select 1 from public.story where id = 'HG')
on conflict do nothing;
