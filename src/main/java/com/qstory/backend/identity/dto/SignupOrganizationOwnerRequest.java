package com.qstory.backend.identity.dto;

/**
 * 아이디·비밀번호 가입 요청. workPhone은 기관 관리자 가입의 선택 항목인 업무용 전화번호다 -
 * 다른 역할 가입에서 보내도 저장하지 않는다.
 */
public record SignupOrganizationOwnerRequest(String loginId, String email, String password, String displayName,
        ConsentPayload consents, String workPhone) {

    /** 전화번호 없이 만드는 기존 호출부(반 코드 가입, 테스트)용. */
    public SignupOrganizationOwnerRequest(String loginId, String email, String password, String displayName,
            ConsentPayload consents) {
        this(loginId, email, password, displayName, consents, null);
    }
}
