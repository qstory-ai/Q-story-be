-- 202: 프리미엄 실물 모험책의 제작 단계와 원고 확인을 주문에 남긴다(MY-19B, MY-20B, MY-25).
-- book_stage는 관리자가 바꾸는 제작 단계다. null이면 아직 손대지 않은 것이고 화면은 이용 중이면 모으기, 끝났으면 편집으로 본다.
-- book_proof_pages는 관리자가 올린 원고 쪽 목록이다. [{"label": "표지", "url": "https://..."}] 모양이다.
-- book_proof_due_on은 원고 확인 마감일, book_ship_expected_on은 배송 예정일이다. 정해지기 전에는 null이다.
-- 보호자가 '이대로 책 만들기'를 누르면 book_proof_confirmed_at을 적고 단계가 PRINTING이 된다.
-- '고칠 곳 보내기'를 누르면 book_proof_note와 book_proof_noted_at을 적고 단계가 EDITING으로 돌아간다.
-- 기본형 주문은 모두 null이다.
alter table public.winter_order
    add column if not exists book_stage text,
    add column if not exists book_proof_pages jsonb,
    add column if not exists book_proof_due_on date,
    add column if not exists book_ship_expected_on date,
    add column if not exists book_proof_confirmed_at timestamptz,
    add column if not exists book_proof_note text,
    add column if not exists book_proof_noted_at timestamptz;

alter table public.winter_order drop constraint if exists winter_order_book_stage_check;
alter table public.winter_order add constraint winter_order_book_stage_check
    check (book_stage in ('COLLECTING', 'EDITING', 'PROOF', 'PRINTING', 'SHIPPING'));
