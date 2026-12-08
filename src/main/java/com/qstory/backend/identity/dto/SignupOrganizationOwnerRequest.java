package com.qstory.backend.identity.dto;

/**
 * 아이디·비밀번호 가입 요청. workPhone은 기관 관리자 가입의 선택 항목인 업무용 전화번호다 -
 * 다른 역할 가입에서 보내도 저장하지 않는다. emailVerificationToken은 이메일 인증(150)을 마치고 받은 토큰이다.
 * 인증이 켜져 있으면 원장·선생님·보호자 가입에 꼭 있어야 한다.
 */
public record SignupOrganizationOwnerRequest(String loginId, String email, String password, String displayName,
        ConsentPayload consents, String workPhone, String emailVerificationToken) {

    /** 전화번호 없이 만드는 기존 호출부(테스트)용. */
    public SignupOrganizationOwnerRequest(String loginId, String email, String password, String displayName,
            ConsentPayload consents) {
        this(loginId, email, password, displayName, consents, null, null);
    }

    public SignupOrganizationOwnerRequest(String loginId, String email, String password, String displayName,
            ConsentPayload consents, String workPhone) {
        this(loginId, email, password, displayName, consents, workPhone, null);
    }
}
