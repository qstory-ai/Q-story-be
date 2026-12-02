-- 인물 한 줄 소개. 꼬마 기자 인물 고르기 카드(2차 수정안 23)에 이름 아래로 나온다.
-- 화면이 인물마다 소개 글을 코드에 들고 있던 것을 이야기 묶음 cast의 intro 값으로 옮긴다(StoryImportService).
-- 값이 없으면 null이고 화면은 「책 제목」 속 친구 같은 기본 소개를 쓴다.
alter table public.story_cast add column if not exists intro varchar(80);

-- 지금 있는 이야기의 주인공 소개. 행이 없는 환경에서는 아무 일도 하지 않는다.
-- 이야기 묶음을 다시 올리면 묶음의 intro 값으로 바뀐다. 헨젤과 그레텔은 FE cast.yaml에도 같은 글이 있다.
update public.story_cast set intro = '밤새 깃발을 만든 로봇 친구' where speaker_id = 'SLEEP-SPK-DUDU';
update public.story_cast set intro = '곰돌이를 구하고 싶은 친구' where speaker_id = 'SLEEP-SPK-DANI';
update public.story_cast set intro = '조약돌로 집에 오는 길을 찾은 오빠' where speaker_id = 'HG-SPK-HANSEL';
update public.story_cast set intro = '열쇠를 찾아 오빠를 구한 동생' where speaker_id = 'HG-SPK-GRETEL';
