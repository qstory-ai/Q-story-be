-- 나 대신 좀 자 줘 12장(SLEEP-F12) 삽화가 512x512 초안이라 다른 장면(1920x1080)보다 화질이 깨져 보였다(QA 12-02).
-- 같은 장면을 1920x1080으로 다시 만든 파일로 바꾼다. 같은 이름을 덮지 않고 새 이름을 써서 CDN 캐시에 옛 그림이 남지 않게 했다.
-- 12-02에 개발 DB만 손으로 고쳤는데 다시 초안으로 돌아가 있어서, 두 서버 모두 마이그레이션으로 맞춘다.
-- 아직 초안을 가리킬 때만 바꾼다.
update public.story_asset
set file = 'illustrations/sleep-f12-hand-telescope-dyn1.webp',
    integrity = 'sha256-WDgLQezShwpQo492YNd5PjBxfoZLcx1mkiLeC4xuVNc='
where story_id = 'SLEEP'
  and slug = 'f12-next-island'
  and file = 'illustrations/sleep-f12-next-island-draft.webp';
