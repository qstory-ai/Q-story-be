package com.qstory.backend.adminsubscription;

/**
 * 관리자 이용권 변경 종류. GRANT는 이용 중이 아닐 때 오늘부터 새로 주기, EXTEND는 이용 중인 이용권의 만료일 늦추기,
 * TERMINATE는 이용 중인 이용권을 지금 끝내기다.
 */
public enum SubscriptionAction {
    GRANT,
    EXTEND,
    TERMINATE
}
