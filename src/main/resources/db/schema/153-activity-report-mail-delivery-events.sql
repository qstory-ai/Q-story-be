-- SES가 알려 준 반송(BOUNCED)과 수신 거부(COMPLAINED)를 activity_report_mail에 남긴다.
-- 발송 직후에는 SENT이고, SNS로 이벤트가 오면 이 둘 중 하나로 바뀐다. 사유는 기존 reason 칸에 쓴다.
alter table public.activity_report_mail drop constraint if exists activity_report_mail_status_check;
alter table public.activity_report_mail add constraint activity_report_mail_status_check
    check (status in ('PENDING', 'SENT', 'FAILED', 'SKIPPED', 'BOUNCED', 'COMPLAINED'));
