-- 동화 작가 첫 장면 완성 글이 아이가 말한 깃발과 상관없이 늘 "장갑 깃발"이라고 했다(QA 12-02).
-- 아이마다 깃발이 달라서 글은 "네가 만든 깃발"로 바꾼다. 아이가 실제로 한 말은 화면이 글 위에 따로 보여 준다.
-- 120에서 넣은 글 그대로인 SLEEP 행만 바꾼다. 운영 중에 따로 고친 글은 건드리지 않는다.

update public.activity_content
   set updated_at = now(),
       content = jsonb_set(content, '{sceneDoneText}', to_jsonb(E'네가 만든 깃발을 단 배가 준비됐어!\n이제 어떤 섬으로 떠나 볼까?'::text))
 where activity = 'AUTHOR'
   and story_id = 'SLEEP'
   and content->>'sceneDoneText' = E'장갑 깃발을 단 배가 준비됐어!\n이제 어떤 섬으로 떠나 볼까?';
