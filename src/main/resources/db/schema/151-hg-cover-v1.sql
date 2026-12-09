-- 헨젤과 그레텔 표지를 40쪽판 그림체로 새로 그린 세로 표지로 바꾼다.
-- 지금 표지(090)는 예전 판 가로 삽화 hg-art-08이라 40쪽판 본문과 그림체가 달랐다.
-- 그림은 삽화 버킷 hansel-gretel/illustrations/hg-cover-v1.webp에 미리 올려 두었다(1200x1600).
-- 경로 형식은 090, 118과 같은 "/story/<slug>/..."로 두면 StoryAssetUrls.forCover()가 버킷 주소로 바꿔 준다.
update public.story
   set cover_image_url = '/story/hansel-gretel/illustrations/hg-cover-v1.webp'
 where id = 'HG' and slug = 'hansel-gretel';
