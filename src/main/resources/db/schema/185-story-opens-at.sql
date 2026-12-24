-- 겨울방학 콘텐츠는 이용권이 있는 사람에게 일주일에 한 편씩 연다.
-- opens_at이 비어 있으면 지금처럼 바로 열린다. 값이 있으면 그 시각 전에는 내용 조회가 막힌다.
-- 서재 목록에는 그대로 보이고 화면이 공개일을 표시한다.
alter table public.story add column if not exists opens_at timestamptz;
