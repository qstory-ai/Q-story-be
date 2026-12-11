package com.qstory.backend.identity.dto;

/** 이메일 인증 응답들(158). */
public final class EmailVerificationResponses {

    private EmailVerificationResponses() {}

    /** 가입 화면이 인증 칸을 보일지 정한다. 꺼져 있으면 인증 없이 가입한다. */
    public record Status(boolean enabled) {}

    /** 코드를 보냈다. 코드 유효 시간과 다시 보내기까지 기다릴 시간(초). */
    public record Sent(long expiresInSeconds, long resendAfterSeconds) {}

    /** 코드를 맞혔다. 가입 요청의 emailVerificationToken에 그대로 싣는다. */
    public record Verified(String verificationToken, long expiresInSeconds) {}
}
