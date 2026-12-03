-- QA-07: p05/p06은 구조 출발 전이다. 곰돌이·소파를 가까운 배경에서 제외한다.
-- 새 자산은 PR 검수 전에 업로드·공개 해시 확인. 기존 파일은 보존한다.
-- 후속 편집을 덮지 않도록 파일과 원본 해시가 모두 일치할 때만 교체한다.
update public.story_asset a
set file = v.new_file, integrity = v.new_integrity
from (values
    ('p05', 'illustrations/sleep-p05-dyn1.webp', 'sha256-/e2r8R+9wS8mCczSqbQE2ZJ4ALV2kUUdl8L5r3tK+Cw=',
     'illustrations/sleep-p05-rescue-d02b73388a96.png', 'sha256-0CtzOIqW91rcPb2ByQb5UnLFCsnVTCh5CTA/HYytDGw='),
    ('p06', 'illustrations/sleep-p06-dyn1.webp', 'sha256-HrG+AfWiNsAvOMgteGw+oIwgkdSmSOvmpcEpjiFuCLw=',
     'illustrations/sleep-p06-rescue-857b0acb08bf.png', 'sha256-hXsKywi/vuoFZA3QF1G/xnXixdj/vOUlmtsaUqe1sz0=')
) as v(slug, old_file, old_integrity, new_file, new_integrity)
where a.story_id = 'SLEEP' and a.slug = v.slug
  and a.file = v.old_file and a.integrity = v.old_integrity;
