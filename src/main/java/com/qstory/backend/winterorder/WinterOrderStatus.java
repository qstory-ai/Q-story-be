package com.qstory.backend.winterorder;

import java.util.Set;

/** 겨울방학 모험대 주문 상태(189). */
public enum WinterOrderStatus {
    /** 주문했고 입금을 기다린다. 기한이 지나면 EXPIRED가 된다. */
    PENDING,
    /** 보호자가 입금 정보를 보내 관리자가 확인하고 있다(ORD-03). 기한이 지나도 그대로 둔다. */
    CHECKING,
    /** 관리자가 입금을 확인했다. 이용권이 열린다. */
    PAID,
    CANCELED,
    EXPIRED,
    /** 보호자가 환불을 요청했다. 환불이 끝날 때까지 이용권은 열려 있다. */
    REFUND_REQUESTED,
    REFUNDED;

    /** 한 계정에 하나만 있을 수 있는 살아 있는 주문. DB 부분 유일 인덱스와 같다. */
    public static final Set<WinterOrderStatus> ACTIVE = Set.of(PENDING, CHECKING, PAID, REFUND_REQUESTED);
    /** 입금을 기다리는 주문. 입금 계좌를 보여 준다. */
    public static final Set<WinterOrderStatus> AWAITING_DEPOSIT = Set.of(PENDING, CHECKING);
    /** 이용권이 열린 주문. */
    public static final Set<WinterOrderStatus> PASS_OPEN = Set.of(PAID, REFUND_REQUESTED);
}
