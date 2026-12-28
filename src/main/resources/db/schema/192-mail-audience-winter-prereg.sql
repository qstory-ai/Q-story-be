-- 관리자 회원 메일 받는 사람에 겨울방학 모험대 사전신청자(WINTER_PREREG_PURCHASE)를 더한다.
-- 사전신청 때 구매 안내 메일 받기를 고르고 취소하지 않은 사람에게 1월 4일 결제 안내를 보내려는 것이다. 비회원 신청도 받는다.
-- 앱 알림(admin_notice_campaign)은 회원에게만 가므로 그대로 둔다. 서버도 알림에서는 이 값을 막는다.
alter table public.mail_campaign drop constraint if exists mail_campaign_audience_check;
alter table public.mail_campaign add constraint mail_campaign_audience_check
    check (audience in ('MARKETING', 'ALL', 'WINTER_PREREG_PURCHASE'));

alter table public.mail_saved_template drop constraint if exists mail_saved_template_audience_check;
alter table public.mail_saved_template add constraint mail_saved_template_audience_check
    check (audience in ('MARKETING', 'ALL', 'WINTER_PREREG_PURCHASE'));
