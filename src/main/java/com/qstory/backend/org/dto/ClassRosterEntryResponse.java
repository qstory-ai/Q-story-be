package com.qstory.backend.org.dto;

import com.qstory.backend.tutor.entity.TutorStudent;
import java.util.UUID;

/**
 * 반 초대로 들어온 학부모가 출석표에서 우리 아이를 고를 때 보는 한 자리 - 아직 학부모가 연결되지 않은 학생의 이름과
 * 출석 번호(지금 명단에서 올린 순서, 1부터)만 내보낸다(연령·부모 정보 없음). 반 코드를 가진 사람만 볼 수 있다.
 *
 * <p>선생님이 적어 둔 보호자 번호 뒷자리는 더 이상 싣지 않는다(2026-12-08). 아이를 고른 뒤 보호자가 직접 입력하고 서버가
 * 비교한다. hasPhoneLast4는 그 확인 단계가 필요한 학생인지 알려 준다. phoneLast4 필드는 예전 클라이언트가 깨지지 않게
 * 이름만 남기고 항상 null이다.
 *
 * <p>이 목록은 반 코드만 있으면 로그인 없이 볼 수 있다. 그래서 이름도 가운데를 가려 내보낸다(2026-12-22). 이아름은 이*름,
 * 아름은 아*이 된다. 프론트 maskName과 같은 규칙이라 화면에서 한 번 더 가려도 모양이 같다. 실명은 서버만 알고,
 * 자리를 골라 새 아이 프로필을 만들 때도 서버가 명단의 실명을 채운다(TutorStudentService.enrollParentInClass).
 */
public record ClassRosterEntryResponse(UUID id, String name, String phoneLast4, Integer number, boolean hasPhoneLast4) {

    public static ClassRosterEntryResponse of(TutorStudent student) {
        return of(student, null);
    }

    public static ClassRosterEntryResponse of(TutorStudent student, Integer number) {
        String last4 = student.getGuardianPhoneLast4();
        return new ClassRosterEntryResponse(
                student.getId(), maskName(student.getName()), null, number, last4 != null && !last4.isBlank());
    }

    /** 첫 글자와 끝 글자만 남기고 가운데를 *로 가린다. 두 글자면 끝 글자를 가린다. 공백은 뺀다. */
    public static String maskName(String name) {
        if (name == null) return null;
        int[] chars = name.replaceAll("\\s+", "").codePoints().toArray();
        if (chars.length <= 1) return new String(chars, 0, chars.length);
        StringBuilder out = new StringBuilder().appendCodePoint(chars[0]);
        if (chars.length == 2) return out.append('*').toString();
        out.append("*".repeat(chars.length - 2));
        return out.appendCodePoint(chars[chars.length - 1]).toString();
    }
}
