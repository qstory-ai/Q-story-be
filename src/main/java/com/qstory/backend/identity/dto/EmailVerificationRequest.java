package com.qstory.backend.identity.dto;

/**
 * 인증 코드 받기. purpose는 생략할 수 있다. "winter-prereg"면 겨울방학 사전신청용 코드다(가입 인증 설정과 상관없이 보낸다).
 * 예전 앱은 email만 보내고 그대로 가입 인증으로 처리된다.
 */
public record EmailVerificationRequest(String email, String purpose) {}
