-- QA 제보에 화면 캡처, 상황, 접속 환경을 함께 남긴다(qa/QaWorkspaceService, QaNotionSync).
-- 캡처는 JPEG·PNG·WebP 한 장(최대 2MB)이고 노션 카드에 그림으로 올린다.
-- environment는 앱이 보낸 기기 구분, 브라우저 정보, 화면 크기, 서버(dev/prod) 같은 짧은 문자열 묶음이다.
alter table public.qa_issue add column if not exists situation text;
alter table public.qa_issue add column if not exists environment jsonb;
alter table public.qa_issue add column if not exists screenshot bytea;
alter table public.qa_issue add column if not exists screenshot_type text;
