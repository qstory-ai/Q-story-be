-- 꼬마 기자증 안내 글에 아이 이름을 넣는다(QA 12-02, "이제 OO이는 진짜 꼬마 기자야").
-- {child}는 화면이 아이의 실제 이름으로 채운다. 이름을 모르면 빈 글이 되고 겹친 공백은 한 칸으로 줄어서
-- 예전 글("이제 진짜 꼬마 기자야.") 그대로 읽힌다. 서버 발급(CredentialService.fill)도 모르는 변수는 빈 글로 채운다.
-- 아직 110의 글 그대로인 기본 행만 바꾼다. 운영 중에 따로 고친 글은 건드리지 않는다.

update public.credential_template
   set updated_at = now(),
       content = jsonb_set(content, '{guide}', to_jsonb('{guest:을/를} 멋지게 인터뷰했어! 이제 {child:이는/는} 진짜 꼬마 기자야.'::text))
 where job = 'REPORTER'
   and kind = 'PASS'
   and story_id is null
   and content->>'guide' = '{guest:을/를} 멋지게 인터뷰했어! 이제 진짜 꼬마 기자야.';
