-- 후속 활동(동화 작가, 꼬마 기자 안내, 읽어 주기)에서 큐돌이가 하는 말은 모두 큐돌이 목소리(Fenrir)로 읽는다.
-- 「헨젤과 그레텔」에는 안내자 큐돌이가 없어서 이야기꾼(Sulafat) 목소리로 나갔다. SLEEP의 큐돌이와 같은 설정으로 넣는다.
-- 주인공이 아니라 인터뷰 대상에는 나오지 않는다. 이야기 행이 없는 환경에서는 아무 일도 하지 않는다.
with added as (
    insert into public.story_cast (id, cast_tag, direction, display_name, profile, role, same_person_key, speaker_id, voice, story_id, main_character, intro)
    select gen_random_uuid(), 'GUIDE',
           'Speak with open, childlike wonder. Slow down and turn thoughtful when asking a question. Ask, do not lecture.',
           '큐돌이',
           'The in-app reading friend who looks at the book together with the child. Sounds like a bright, innocent child of about the same age, not a teacher. Not a character in the story.',
           'GUIDE', null, 'HG-SPK-GUIDE', 'Fenrir', 'HG', false, null
    from public.story s
    where s.id = 'HG'
      and not exists (select 1 from public.story_cast c where c.story_id = 'HG' and c.role = 'GUIDE')
    returning story_id
)
update public.story
set cast_version = cast_version || '-qdori-guide-v1'
where id in (select story_id from added)
  and cast_version not like '%-qdori-guide-v1';
