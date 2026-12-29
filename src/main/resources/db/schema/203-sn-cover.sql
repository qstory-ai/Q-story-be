-- 눈사람은 여름에 뭘 할까?(SN) 표지를 본문 42쪽 삽화(동글이 도착 장면)로 채운다.
-- SN은 표지 마이그레이션이 없어 운영 story.cover_image_url이 비어 있었고, 서재·홈 카드·모험대 주차 화면에 책 아이콘만 떴다.
-- dev는 같은 값을 손으로 넣어 둔 상태라 비어 있을 때만 채운다.
-- 그림은 삽화 버킷 snowman-summer/illustrations/sn50-p42-donggle-arrives-s1.webp에 이미 있다(1920x1080).
-- 경로 형식은 118, 151과 같은 "/story/<slug>/..."로 두면 StoryAssetUrls.forCover()가 버킷 주소로 바꿔 준다.
update public.story
   set cover_image_url = '/story/snowman-summer/illustrations/sn50-p42-donggle-arrives-s1.webp'
 where id = 'SN' and slug = 'snowman-summer'
   and (cover_image_url is null or cover_image_url = '');
