package com.qstory.backend.org.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.org.dto.AddClassStudentRequest;
import com.qstory.backend.org.dto.ClassRosterEntryResponse;
import com.qstory.backend.tutor.entity.TutorStudent;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ClassServiceGuardianPhoneLast4Test {

    @Test
    void 뒷자리를_적으면_숫자_4자리만_남긴다() {
        assertThat(ClassService.guardianPhoneLast4(new AddClassStudentRequest("하늘", null, null, " 1234 "))).isEqualTo("1234");
    }

    @Test
    void 뒷자리가_4자리가_아니면_막는다() {
        assertThatThrownBy(() -> ClassService.guardianPhoneLast4(new AddClassStudentRequest("하늘", null, null, "123")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> ClassService.guardianPhoneLast4(new AddClassStudentRequest("하늘", null, null, "12345")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void 뒷자리가_없으면_전체_번호의_마지막_4자리를_쓴다() {
        assertThat(ClassService.guardianPhoneLast4(new AddClassStudentRequest("하늘", "010-1234-5678", true, null)))
                .isEqualTo("5678");
    }

    @Test
    void 둘_다_없으면_null() {
        assertThat(ClassService.guardianPhoneLast4(new AddClassStudentRequest("하늘", null, null, ""))).isNull();
    }

    @Test
    void 명단_응답에는_뒷자리_대신_있는지만_실린다() {
        // 출석표는 로그인 없이 열리므로 뒷자리 자체는 내보내지 않는다(148). 보호자가 직접 넣어 확인한다.
        TutorStudent student = TutorStudent.builder().id(UUID.randomUUID()).name("하늘").guardianPhoneLast4("1234").build();
        ClassRosterEntryResponse entry = ClassRosterEntryResponse.of(student, 3);
        assertThat(entry.phoneLast4()).isNull();
        assertThat(entry.hasPhoneLast4()).isTrue();
        assertThat(entry.number()).isEqualTo(3);
        TutorStudent without = TutorStudent.builder().id(UUID.randomUUID()).name("별").build();
        assertThat(ClassRosterEntryResponse.of(without).hasPhoneLast4()).isFalse();
    }
}
