package com.qstory.backend.adminmail;

import java.time.Instant;

/**
 * 가입 안내 메일의 세 판. 노션 「Sprint 3 총정리」 [4] 웰컴메일 사양.
 *
 * <p>BEFORE_PRESALE(1)과 PRESALE_OPEN(2)은 Winter 1기 안내가 든 광고 메일이다. 제목에 (광고)를 붙이고
 * 아래쪽에 사업자 정보와 수신 거부 안내를 넣는다. BASIC(3)은 광고 문구가 한 줄도 없는 서비스 안내 메일이다.
 * 정보통신망법 제50조에 따라 광고가 한 줄이라도 들어가면 메일 전체가 광고가 되므로 BASIC에는 Winter 안내를 넣지 않는다.
 */
public enum WelcomeVariant {
    /** (1) 사전 신청 전. Winter 안내와 "12월 28일 사전 신청 시작". 버튼 없음. */
    BEFORE_PRESALE,
    /** (2) 사전 신청 오픈 후. Winter 안내와 "1월 3일까지 사전 신청", 프로그램 보기 버튼. */
    PRESALE_OPEN,
    /** (3) 기본. Winter 안내와 광고 표시 없음. */
    BASIC;

    public boolean advertising() {
        return this != BASIC;
    }

    /**
     * 가입한 보호자에게 갈 판. 마케팅 수신 동의자는 사전 신청 기준일 전이면 (1), 기준일부터는 (2).
     * 동의하지 않았거나 운영자가 Winter 안내를 꺼 두었으면 (3).
     */
    public static WelcomeVariant pick(boolean marketing, boolean winterEnabled, Instant now, Instant presaleOpensAt) {
        if (!marketing || !winterEnabled) return BASIC;
        return now.isBefore(presaleOpensAt) ? BEFORE_PRESALE : PRESALE_OPEN;
    }
}
