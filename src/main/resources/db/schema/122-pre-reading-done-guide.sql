-- 책 읽기 전 활동 완료 화면의 안내 글을 바꾼다(QA 12-02).
-- 111에서는 시안대로 시작 화면 안내 글과 같은 글을 넣었다. 큐돌이가 완료 화면에서 처음 안내를 다시 읽어서 어색했다.
-- 아직 옛 글 그대로인 행만 바꾼다. 운영 중에 따로 고친 글은 건드리지 않는다.

update public.activity_content
   set updated_at = now(),
       content = jsonb_set(content, '{doneGuide}', to_jsonb('상상한 이야기가 맞는지 책에서 확인해 볼까요?'::text))
 where activity = 'PRE_READING'
   and content->>'doneGuide' = '표지를 보고 어떤 이야기가 펼쳐질지 상상해 볼까요?';
