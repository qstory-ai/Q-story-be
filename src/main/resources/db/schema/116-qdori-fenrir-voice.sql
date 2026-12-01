-- 큐돌이의 실시간 안내·질문·답변에 같은 Fenrir 목소리를 사용한다.
with changed as (
    update public.story_cast
    set voice = 'Fenrir'
    where display_name = '큐돌이' and voice is distinct from 'Fenrir'
    returning story_id
)
update public.story
set cast_version = cast_version || '-qdori-fenrir-v1'
where id in (select story_id from changed)
  and cast_version not like '%-qdori-fenrir-v1';

-- 기다리는 동안 재생하는 녹음도 같은 목소리로 교체한다. 원본 파일은 보존한다.
update public.story_asset a
set file = v.file, integrity = v.integrity, rendered_voice = 'Fenrir', rendered_at = now()
from (values
    ('dialogue-thinking-1', 'https://kbghxgejrkebdhjwizbr.supabase.co/storage/v1/object/public/qstory-story-audio/sleep-for-me/audio/qdori-fenrir-1-504f99ead68f.mp3', 'sha256-UE+Z6taPZTQugmyMkktsFmsZ666pdu6HV0p04VIviIc='),
    ('dialogue-thinking-2', 'https://kbghxgejrkebdhjwizbr.supabase.co/storage/v1/object/public/qstory-story-audio/sleep-for-me/audio/qdori-fenrir-2-8f7818ddc18d.mp3', 'sha256-j3gY3cGNuVWmw0vk7PNqzUWZ1sCTuQ44A/Db0uiGu4c='),
    ('dialogue-thinking-3', 'https://kbghxgejrkebdhjwizbr.supabase.co/storage/v1/object/public/qstory-story-audio/sleep-for-me/audio/qdori-fenrir-3-a708eb57b4e0.mp3', 'sha256-pwjrV7Tg+JnDto98vVo/yABVlnw12OqZDsq8qJ/6msI=')
) as v(slug, file, integrity)
where a.story_id = 'SLEEP' and a.category = 'NARRATION' and a.slug = v.slug
  and a.file is distinct from v.file;
