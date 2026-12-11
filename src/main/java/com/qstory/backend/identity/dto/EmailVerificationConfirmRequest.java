package com.qstory.backend.identity.dto;

/** 받은 6자리 코드 확인. */
public record EmailVerificationConfirmRequest(String email, String code) {}
