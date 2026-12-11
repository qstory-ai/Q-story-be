-- QA 제보와 노션 QA 카드 연동(qa/QaNotionSync). 카드 하나가 제보 하나와 이어진다.
-- notion_status는 마지막으로 노션에서 보았거나 노션에 쓴 Status 이름이다. 이 값과 다르면 노션에서 바뀐 것이다.
alter table public.qa_issue add column if not exists notion_page_id text;
alter table public.qa_issue add column if not exists notion_status text;
create unique index if not exists qa_issue_notion_page_idx on public.qa_issue(notion_page_id) where notion_page_id is not null;
