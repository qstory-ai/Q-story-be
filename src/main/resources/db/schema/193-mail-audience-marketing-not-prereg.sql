-- 관리자 회원 메일 받는 사람에 MARKETING_NOT_PREREG를 더한다.
-- 마케팅 수신 동의 회원 중 겨울방학 모험대 사전신청을 아직 하지 않은 사람이다. 사전신청 오픈 안내 메일을 이미 신청한 사람에게 보내지 않으려는 것이다.
-- 앱 알림(admin_notice_campaign)은 그대로 둔다. 서버도 알림에서는 이 값을 막는다.
alter table public.mail_campaign drop constraint if exists mail_campaign_audience_check;
alter table public.mail_campaign add constraint mail_campaign_audience_check
    check (audience in ('MARKETING', 'ALL', 'WINTER_PREREG_PURCHASE', 'MARKETING_NOT_PREREG'));

alter table public.mail_saved_template drop constraint if exists mail_saved_template_audience_check;
alter table public.mail_saved_template add constraint mail_saved_template_audience_check
    check (audience in ('MARKETING', 'ALL', 'WINTER_PREREG_PURCHASE', 'MARKETING_NOT_PREREG'));
