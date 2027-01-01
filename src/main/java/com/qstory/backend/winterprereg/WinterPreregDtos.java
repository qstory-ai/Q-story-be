package com.qstory.backend.winterprereg;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 겨울방학 사전신청(187) 요청과 응답. 시각은 한국 시간(+09:00)이 붙은 ISO-8601 글자다.
 * ObjectMapper 설정과 상관없이 숫자로 바뀌지 않게 시각 칸에 @JsonFormat(STRING)을 붙였다.
 */
public final class WinterPreregDtos {

    private WinterPreregDtos() {}

    /** 사전신청 화면이 처음 부른다. guestVerificationAvailable은 비회원 인증 코드를 실제로 보낼 수 있는지다. */
    public record Status(String eventCode, boolean open,
                         @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime opensAt,
                         @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime closesAt,
                         boolean guestVerificationAvailable) {}

    /** 로그인한 보호자의 신청. 이메일은 계정 이메일을 쓴다. product는 BASIC, PREMIUM, UNDECIDED 또는 null. */
    public record MemberRequest(String product, Boolean privacyAgreed, Boolean purchaseMailOptIn, String entryFrom,
                                String utmSource) {}

    /** 비회원 신청. verificationToken은 POST /v1/auth/email-verification/confirm이 준 값이다. */
    public record GuestRequest(String email, String verificationToken, String product, Boolean privacyAgreed,
                               Boolean purchaseMailOptIn, String entryFrom, String utmSource) {}

    /** 비회원 신청 내역 찾기. verificationToken은 purpose=winter-prereg로 받은 코드를 confirm해서 받은 값이다. */
    public record GuestLookupRequest(String email, String verificationToken) {}

    /** 구매 안내 메일 수신 여부 바꾸기. 할인 자격과는 상관없다. */
    public record MailRequest(Boolean purchaseMailOptIn) {}

    /** member는 계정에 이어졌는지(user_id가 있는지)다. */
    public record Application(UUID id, String eventCode, String email, String product, boolean purchaseMailOptIn,
                              @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime createdAt, boolean member) {}

    /** created=false면 이미 신청한 내역을 그대로 돌려준 것이다. */
    public record SubmitResult(boolean created, Application application) {}

    public record Mine(boolean applied, Application application) {}

    /**
     * 비회원 조회 결과. guestKey는 찾은 신청에만 쓰는 30분짜리 열쇠다(신청이 없거나 서버에 서명 키가 없으면 null).
     * 이 열쇠로 POST /guest/mail, /guest/cancel을 부른다.
     */
    public record GuestLookup(boolean applied, Application application, String guestKey,
                              @JsonFormat(shape = JsonFormat.Shape.STRING) OffsetDateTime guestKeyExpiresAt) {}

    /** 비회원 구매 안내 메일 끄기·켜기. */
    public record GuestMailRequest(String guestKey, Boolean purchaseMailOptIn) {}

    /** 비회원 신청 취소. */
    public record GuestKeyRequest(String guestKey) {}
}
