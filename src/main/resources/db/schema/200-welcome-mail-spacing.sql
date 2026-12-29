-- 피그마 MAIL-02(3164:9545) 가입 안내 메일 문구가 12-29에 띄어쓰기 몇 군데 바뀌었다.
-- 쉬어가고 → 쉬어 가고, 만나볼 → 만나 볼, 읽어주지 → 읽어 주지, 신나 했나요 → 신나했나요.
-- 저장본(WELCOME)이 코드 기본 문구보다 우선이라 코드만 고치면 메일에 그대로 나간다. 183처럼 저장본의 해당 구절만 바꾼다.
-- 예전 구절이 그대로 있을 때만 바꾸므로, 그 사이 관리자가 고친 문구는 건드리지 않는다.
update public.mail_template
set content = jsonb_set(content, '{intro}',
        to_jsonb(replace(content ->> 'intro', '쉬어가고 싶은 날이', '쉬어 가고 싶은 날이'))),
    updated_at = now()
where template_key = 'WELCOME'
  and content ->> 'intro' like '%쉬어가고 싶은 날이%';

update public.mail_template
set content = jsonb_set(content, '{introAfter}',
        to_jsonb(replace(content ->> 'introAfter', '다시 만나볼 수 있어요.', '다시 만나 볼 수 있어요.'))),
    updated_at = now()
where template_key = 'WELCOME'
  and content ->> 'introAfter' like '%다시 만나볼 수 있어요.%';

update public.mail_template
set content = jsonb_set(content, '{introAfter}',
        to_jsonb(replace(content ->> 'introAfter', '함께 읽어주지 못한 날에도,', '함께 읽어 주지 못한 날에도,'))),
    updated_at = now()
where template_key = 'WELCOME'
  and content ->> 'introAfter' like '%함께 읽어주지 못한 날에도,%';

update public.mail_template
set content = jsonb_set(content, '{closingBody}',
        to_jsonb(replace(content ->> 'closingBody', '가장 신나 했나요?', '가장 신나했나요?'))),
    updated_at = now()
where template_key = 'WELCOME'
  and content ->> 'closingBody' like '%가장 신나 했나요?%';
