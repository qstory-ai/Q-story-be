-- 12-15 피그마 크로스체크: 헨젤과 그레텔 취재 주제 카드 태그는 인물 이름만이다(02 · 1896:3045, "아버지" · "마녀" · "헨젤과 그레텔").
-- 화면 기본값은 "{guest} 인터뷰"이고 나 대신 좀 자 줘 시안(1489:2118 "두두 인터뷰")은 그대로라 이 책만 문구를 덮어쓴다.

update public.activity_content
set content = content || jsonb_build_object('topicTag', '{guest}'),
    updated_at = now()
where activity = 'REPORTER' and story_id = 'HG' and not content ? 'topicTag';
