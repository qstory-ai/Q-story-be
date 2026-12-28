package com.qstory.backend.adminmail;

/**
 * 메일 받을 사람. MARKETING: 마케팅 수신 동의 회원(홍보). ALL: 전체 회원(서비스 안내, 홍보 내용 금지).
 * WINTER_PREREG_PURCHASE: 겨울방학 모험대 사전신청 때 "구매 안내 메일 받기"를 고르고 취소하지 않은 사람(비회원 포함).
 * 1월 4일 구매가 열릴 때 결제 안내를 보내는 데 쓴다. 회원 메일에만 있고 앱 알림(adminnotice)에는 쓸 수 없다.
 * MARKETING_NOT_PREREG: MARKETING과 같은 기준에서 모험대 사전신청을 이미 한 사람(취소하지 않은 신청)을 뺀다.
 * 사전신청 오픈 안내 메일에 쓴다. 이것도 회원 메일 전용이다.
 */
public enum MailAudience {
    MARKETING,
    ALL,
    WINTER_PREREG_PURCHASE,
    MARKETING_NOT_PREREG
}
