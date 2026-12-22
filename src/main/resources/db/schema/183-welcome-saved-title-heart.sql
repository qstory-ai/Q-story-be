-- 12-22 오전 관리자 화면에서 저장된 가입 안내 메일 문구(WELCOME)에 예전 시안의 제목 마침표와 💜가 남아 있다.
-- 저장본이 기본 문구보다 우선이라 코드 기본값을 고쳐도 메일에 그대로 나간다.
-- 기획 요청(12-23)대로 그 두 군데만 지운다. 값이 예전 문구와 정확히 같을 때만 바꾸므로, 그 사이 관리자가 고친 문구는 건드리지 않는다.
update public.mail_template
set content = jsonb_set(content, '{greetingTitle}', to_jsonb('보호자님, 반갑습니다 😊'::text)),
    updated_at = now()
where template_key = 'WELCOME'
  and content ->> 'greetingTitle' = '보호자님, 반갑습니다. 😊';

update public.mail_template
set content = jsonb_set(content, '{introAfter}',
        to_jsonb(replace(content ->> 'introAfter', '**함께 나눌 이야기가 생겨요. 💜**', '**함께 나눌 이야기가 생겨요.**'))),
    updated_at = now()
where template_key = 'WELCOME'
  and content ->> 'introAfter' like '%**함께 나눌 이야기가 생겨요. 💜**%';
