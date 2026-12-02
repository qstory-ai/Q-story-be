-- 12-02 QA 3차 SLEEP 콘텐츠 수정. 행이 아직 예전 값일 때만 바꾼다.

-- 동화 작가 장면 1(내가 만든 깃발) 첫 질문. 읽기 기록이 없으면 서버 기본 계획 질문이 섬 이야기로 흘렀다.
update public.activity_content
set content = content || jsonb_build_object('sceneOneQuestion',
        '{hero}의 배에 달 깃발을 네가 새로 만든다면' || chr(10) || '무엇으로 어떻게 만들고 싶어?')
where story_id = 'SLEEP' and activity = 'AUTHOR'
  and not content ? 'sceneOneQuestion';

-- 자막 "스윑"의 윑 글자가 아이 화면 글꼴(나눔스퀘어라운드)에서 빈 글자라 "스 ," 처럼 보였다.
-- 소리는 그대로 두고 글자만 "스윕"으로 바꾼다. narration_text도 같이 바꿔 낭독 불일치로 잡히지 않게 한다.
update public.story_segment
set payload = jsonb_set(payload, '{text}', to_jsonb(replace(payload->>'text', '스윑', '스윕'))),
    narration_text = replace(narration_text, '스윑', '스윕')
where id = '96ea2b23-53bb-45f5-909a-6adf39d2e52f'
  and payload->>'text' like '%스윑%';

-- 삽화 교체. 파일 이름을 새로 지어서 CDN 캐시를 피한다.
-- p27 빨간 색종이가 두두 안테나 위 대신 바닥에 떨어져 있게, p28 흐릿함 개선, p30 밤 장면 밝기를 앞뒤 장면에 맞춤.
-- p36 발이 상자 옆면을 뚫고 나온 것처럼 보였다. 두 번 다시 그려도 같아서 다리를 상자 안에 숨긴 그림으로 바꾼다.
update public.story_asset a
set file = v.file, integrity = v.integrity
from (values
    ('p27', 'illustrations/sleep-p27-dyn1.webp', 'illustrations/sleep-p27-dyn1-floor.webp', 'sha256-W1IX6MfgT31Mhtlc0D+CgUqwjmWhOpsIVxXSRWQa6Pw='),
    ('p28', 'illustrations/sleep-p28-dyn1.webp', 'illustrations/sleep-p28-dyn1-sharp.webp', 'sha256-DNvVv3L0zofVo+3ZdBv04xF7lGnpYVB9q6VZ+MrBMLg='),
    ('p30', 'illustrations/sleep-p30-dyn1.webp', 'illustrations/sleep-p30-dyn1-night.webp', 'sha256-8Mi1cngdlOL0AQdh+QYtFMF2Y7PqDIqecg1b6m+OKwM='),
    ('p36', 'illustrations/sleep-p36-dyn2.webp', 'illustrations/sleep-p36-dyn3.webp', 'sha256-NEuESofw40MoXdsY+pnXciTOnfDM8y8s+SjbCU0UGUs=')
) as v(slug, old_file, file, integrity)
where a.story_id = 'SLEEP' and a.slug = v.slug and a.file = v.old_file;
