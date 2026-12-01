-- 서재 정렬 값과 독서 중 대화 기록 알림 문구.
--
-- 1. 서재 최신순(story.published_at)
--    이야기가 서재에 처음 올라온 때다. 처음 임포트할 때 StoryImportService가 적고 다시 임포트해도 그대로 둔다.
--    이미 있는 이야기는 가장 이른 편집 기록(story_revision)으로 채운다.
--    편집 기록이 없으면 가장 이른 읽기 회차(story_sessions), 그것도 없으면 지금 시각을 쓴다.
--
-- 2. 서재 인기순
--    따로 칸을 두지 않고 child_reading_progress에서 이야기별 줄 수를 센다. (아이, 이야기)마다 한 줄이라 읽기 시작한 아이 수다.
--    카탈로그를 부를 때마다 세므로 story_id 색인을 둔다.
--
-- 3. 대화 기록 알림 문구(activity_content READING)
--    독서 중 큐돌이와 대화를 닫으면 뜨는 알림 글이다. 다른 활동 문구와 같이 기본 행 위에 이야기 행을 덮는다.
--
-- 4. 「나 대신 좀 자 줘!」 표지를 피그마 2차 수정안의 표지 그림으로 바꾼다.
--    그림은 삽화 버킷 sleep-for-me/illustrations/sleep-cover-v2.webp에 미리 올려 두었다(1200x1600).
--    같은 이름을 덮어쓰면 CDN이 옛 그림을 주므로 새 이름을 쓴다. 경로 형식은 090과 같다.
--    운영 DB에는 SLEEP이 아직 없어서 이 줄은 개발 DB에만 걸린다.

alter table public.story add column if not exists published_at timestamptz;

update public.story s
   set published_at = coalesce(
           (select min(r.created_at) from public.story_revision r where r.story_id = s.id),
           (select min(x.created_at) from public.story_sessions x where x.story_id = s.id),
           now())
 where s.published_at is null;

create index if not exists child_reading_progress_story_idx on public.child_reading_progress (story_id);

alter table public.activity_content drop constraint if exists activity_content_activity_check;
alter table public.activity_content add constraint activity_content_activity_check
    check (activity in ('COMMON', 'PICK', 'PRE_READING', 'READING', 'REPORTER', 'AUTHOR', 'ROBOT'));

insert into public.activity_content (activity, story_id, content) values
('READING', null, $json${
  "savedToast": "큐돌이와 나눈 이야기를 기록해 뒀어. 이야기를 이어서 들어 보자!"
}$json$::jsonb)
on conflict do nothing;

insert into public.activity_content (activity, story_id, content)
select 'READING', 'SLEEP', $json${
  "savedToast": "큐돌이와 나눈 이야기를 기록해 뒀어. {hero:과/와} {buddy}의 이야기를 이어서 들어 보자!"
}$json$::jsonb
 where exists (select 1 from public.story where id = 'SLEEP')
on conflict do nothing;

update public.story
   set cover_image_url = '/story/sleep-for-me/illustrations/sleep-cover-v2.webp'
 where id = 'SLEEP' and slug = 'sleep-for-me';
