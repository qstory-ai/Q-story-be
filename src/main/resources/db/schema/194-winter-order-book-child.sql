-- 194: 프리미엄 주문에 실물 그림책을 만들 아이를 남긴다.
-- 프리미엄은 아이 한 명 기준으로 맞춤 PDF와 실물책 한 권을 만든다. 주문할 때 고른 아이를 저장해야 제작할 수 있다.
-- 이름은 주문 시점 이름을 그대로 남긴다(나중에 아이 이름을 바꾸거나 지워도 제작 기록이 남게).
-- 아이를 지우면 id만 비우고 이름은 둔다. 기본형과 관리자 부여 주문은 둘 다 null이다.
alter table public.winter_order
    add column if not exists book_child_id uuid references public.parent_child(id) on delete set null,
    add column if not exists book_child_name text;
