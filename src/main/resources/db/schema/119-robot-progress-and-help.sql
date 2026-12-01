-- 로봇 만들기 후속 작업.
--
-- 1. 그림 작업의 실제 단계(realtime_image.stage)
--    status(QUEUED · GENERATING · READY · FAILED)만으로는 그림 설명을 쓰는 중인지 그리는 중인지 알 수 없다.
--    QUEUED 자리 잡음, PROMPT 그림 설명 쓰는 중, DRAWING 그리는 중, SAVING 줄여서 올리는 중, DONE 끝.
--    GET /v1/realtime-images/{id}가 이 값과 percent를 같이 내려 준다. 예전 행은 null이고 status로 짐작한다.
--
-- 2. 로봇 활동 문구(activity_content ROBOT 기본 행)
--    설계 노트 세 번째 질문을 시안 문구로 바꾼다.
--    만드는 중 화면의 세 단계 이름, 도와줘 큐돌이 힌트 글, 더 말할래 안내 글을 새로 넣는다.
--    이야기별 행이 있으면 그 행이 위에 덮인다(ActivityContentService).

alter table public.realtime_image add column if not exists stage varchar(16);
alter table public.realtime_image drop constraint if exists realtime_image_stage_check;
alter table public.realtime_image add constraint realtime_image_stage_check
    check (stage is null or stage in ('QUEUED', 'PROMPT', 'DRAWING', 'SAVING', 'DONE'));

update public.activity_content
   set updated_at = now(),
       content = jsonb_set(content, '{questions,2,noteQuestion}', '"왜 그런 걸 했으면 해?"'::jsonb)
 where activity = 'ROBOT' and story_id is null
   and jsonb_typeof(content -> 'questions') = 'array'
   and jsonb_array_length(content -> 'questions') = 3;

update public.activity_content
   set updated_at = now(),
       content = content || $json${
  "generatingSteps": ["설계 노트 정리", "로봇 그리기", "활동지 꾸미기"],
  "helpTitle": "큐돌이의 힌트",
  "helpText": "이렇게 말해 봐도 좋아!",
  "moreTalkPrompt": "좋아! 설계 노트에 더 보태고 싶은 생각을 들려줘."
}$json$::jsonb
 where activity = 'ROBOT' and story_id is null;
