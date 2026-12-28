-- 겨울 모험대 알림 on/off(마이페이지 설정 MY-21). notification_settings에 컬럼을 더하는 관례를 따른다(040 참고).
-- 모험이 열리는 날 알림(월·수·금)과 주간 리포트 알림(일요일 오전 9시). 이용권을 산 보호자가 받는 안내라 기본으로 켠다.
alter table public.notification_settings
    add column if not exists adventure_open_enabled boolean not null default true,
    add column if not exists adventure_report_enabled boolean not null default true;
