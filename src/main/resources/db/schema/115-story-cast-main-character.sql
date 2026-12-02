-- 이야기 주인공 표시. 꼬마 기자 인터뷰 대상은 주인공만 고를 수 있다.
-- 「나 대신 좀 자 줘!」에서 아빠까지 인터뷰 대상으로 나와서, 인물마다 주인공 여부를 둔다.
-- 이야기 묶음(cast)의 mainCharacter 값으로 들어온다(StoryImportService). 값이 없으면 주인공이 아니다.
-- 한 이야기에 주인공 표시가 하나도 없으면 서버가 인물 전체를 인터뷰 대상으로 보여 준다.
alter table public.story_cast add column if not exists main_character boolean not null default false;

-- 지금 있는 이야기의 주인공. 행이 없는 환경에서는 아무 일도 하지 않는다.
update public.story_cast set main_character = true
where speaker_id in ('SLEEP-SPK-DANI', 'SLEEP-SPK-DUDU', 'HG-SPK-HANSEL', 'HG-SPK-GRETEL');
