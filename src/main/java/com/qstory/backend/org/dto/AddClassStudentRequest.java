package com.qstory.backend.org.dto;

/**
 * 체험 모드에서 선생님이 미리 가입하지 않은 아이를 그 자리에서 반 명단에 올린다. 이름은 필수다.
 * guardianPhone은 선택이다. 체험 뒤 운영진이 보호자에게 연결 링크 문자를 보낼 번호이고(113), 적었으면 guardianConsent가
 * true여야 한다(선생님이 보호자 동의를 받았다는 확인).
 * guardianPhoneLast4도 선택이다. 선생님이 미리 명단을 만들 때 적는 보호자 번호 뒷자리 4자리로, 학부모가 반 코드로 들어와
 * 아이를 고를 때 한 번 더 확인하는 데 쓴다(139, 148). 문자 동의는 필요 없다.
 * birthYear도 선택이다. 반 연동 개편(2026-12-08)의 일괄 등록 표에서 출생연도를 적으면 나이 칸을 채운다.
 */
public record AddClassStudentRequest(
        String name, String guardianPhone, Boolean guardianConsent, String guardianPhoneLast4, Integer birthYear) {

    public AddClassStudentRequest(String name, String guardianPhone, Boolean guardianConsent, String guardianPhoneLast4) {
        this(name, guardianPhone, guardianConsent, guardianPhoneLast4, null);
    }
}
