-- 메일에 넣는 이벤트 안내(12-19). 가입 안내 메일이 마케팅 수신 동의자에게 진행 중인 이벤트 블록을 넣는다.
-- 이벤트마다 기간과 단계가 있고 단계마다 안내 문구와 버튼이 다르다. 다음 이벤트는 코드 수정 없이 관리자 화면에서 만든다.
-- block: 머리 라벨(eyebrow), 제목(title), 본문(intro), 요일 목록(schedule: label, text), 맺음 본문(outro), 그림(icon: snow 또는 빈 값).
-- phases: 배열. name, startsAt, endsAt(비면 다음 단계 시작 전까지, 마지막이면 이벤트 끝까지), notice, buttonLabel, buttonUrl(둘 다 비면 버튼 없음).
-- 기간은 starts_at 이상 ends_at 미만. 시각 글자는 ISO-8601.
create table if not exists public.mail_event (
    id uuid primary key default gen_random_uuid(),
    code text not null,
    name text not null,
    enabled boolean not null default false,
    block jsonb not null default '{}'::jsonb,
    phases jsonb not null default '[]'::jsonb,
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    created_by uuid,
    updated_by uuid,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    constraint mail_event_period_check check (starts_at < ends_at)
);

create unique index if not exists mail_event_code_idx on public.mail_event (code);

do $$
begin
    if exists (select 1 from pg_roles where rolname = 'anon') then
        execute 'revoke all on public.mail_event from anon';
    end if;
    if exists (select 1 from pg_roles where rolname = 'authenticated') then
        execute 'revoke all on public.mail_event from authenticated';
    end if;
end $$;

-- Winter 1기. 문구는 노션 「Sprint 3 총정리」 [4] 웰컴메일 원문. 사전 신청 예고(12-28 전, 버튼 없음) → 사전 신청(12-28 ~ 1-3, 버튼).
-- 1월 4일 0시(서울)에 기간이 끝나 가입 안내 메일은 저절로 기본판으로 돌아간다. 이미 있으면 건드리지 않는다.
insert into public.mail_event (code, name, enabled, starts_at, ends_at, block, phases)
values ('winter-2027-1', '겨울방학 그림책 모험대 1기', true,
        '2026-12-18T00:00:00+09:00', '2027-01-04T00:00:00+09:00',
        '{"eyebrow": "겨울방학 그림책 모험대 1기 · 5~7세", "title": "“오늘은 무슨 책 읽지?”\n“다 읽고 나면 뭘 해 주지?”", "intro": "방학 동안 아이와 꾸준히 책을 읽고 싶어도, 매번 책을 고르고 놀이까지 준비하기는 쉽지 않죠.\n\n**1월 한 달, 매주 새 그림책 한 편과 그다음에 할 놀이까지 Q-Story가 준비할게요.**", "schedule": [{"label": "월", "text": "큐돌이와 새 그림책을 읽어요."}, {"label": "수", "text": "책 속 주인공에게 궁금했던 걸 직접 물어봐요."}, {"label": "금", "text": "아이의 생각을 그림이나 이야기로 만들어요."}], "outro": "매주 독서 리포트에서 아이가 어떤 말을 했는지 살펴보세요.\n\n그리고 4주 뒤, **세상에 한 권뿐인 우리 아이의 그림책**이 완성돼요. 아이가 주인공에게 건넨 질문부터 직접 지은 이야기와 작품까지, 한 장 한 장 엮어 드려요. 온라인에서 아이와 함께 펼쳐 보세요.", "icon": "snow"}'::jsonb,
        '[{"name": "사전 신청 예고", "startsAt": "2026-12-18T00:00:00+09:00", "endsAt": null, "notice": "**12월 28일, 회원 홈에서 사전 신청을 시작해요.**\n\n미리 신청하면 1월 4일부터 4주 이용권을 할인가로 구매할 수 있어요. 신청할 때는 결제하지 않아요.", "buttonLabel": "", "buttonUrl": ""}, {"name": "사전 신청", "startsAt": "2026-12-28T00:00:00+09:00", "endsAt": null, "notice": "**1월 3일까지 사전 신청을 받아요.**\n\n미리 신청하면 1월 4일부터 4주 이용권을 할인가로 구매할 수 있어요. 신청할 때는 결제하지 않아요.", "buttonLabel": "4주 프로그램과 할인 혜택 보기 →", "buttonUrl": "https://demo.qstory.ai.kr/login?next=/"}]'::jsonb)
on conflict (code) do nothing;
