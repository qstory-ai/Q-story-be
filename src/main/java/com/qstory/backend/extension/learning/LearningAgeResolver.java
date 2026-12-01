package com.qstory.backend.extension.learning;

import com.qstory.backend.common.util.ChildAge;
import com.qstory.backend.conversationrecord.ConversationAttribution;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 모든 대화 모드의 말투를 요청자 소유 아이·학생의 저장된 나이대로 조절한다. */
@Component
public class LearningAgeResolver {

    private static final Logger log = LoggerFactory.getLogger(LearningAgeResolver.class);
    private static final Pattern FIRST_NUMBER = Pattern.compile("\\d+");

    private final ChildRepository children;
    private final TutorStudentRepository students;

    public LearningAgeResolver(ChildRepository children, TutorStudentRepository students) {
        this.children = children;
        this.students = students;
    }

    public LearningState apply(LearningState state, ConversationAttribution who) {
        if (state == null || !"UNKNOWN".equals(state.ageBand())
                || who == null || who.userId() == null) {
            return state;
        }
        String band;
        try {
            band = band(age(who));
        } catch (RuntimeException failure) {
            // 나이대는 질문 난도 참고값일 뿐이라 조회가 실패해도 대화는 그대로 간다.
            log.warn("storypal.age-lookup-failed reason={}", failure.getClass().getSimpleName());
            return state;
        }
        if ("UNKNOWN".equals(band)) {
            return state;
        }
        // 첫 턴이면 나이대에 맞는 시작 난도로, 대화 중간이면 지금까지의 상태는 두고 나이대만 바꾼다.
        return state.turnIndex() == 0 ? LearningState.initial(band) : new LearningState(
                band, state.difficulty(), state.hintLevel(), state.successStreak(), state.turnIndex(),
                state.lastQuestionType(), state.peerPhase());
    }

    private Integer age(ConversationAttribution who) {
        if (who.childId() != null) {
            return children.findByIdAndParent_Id(who.childId(), who.userId())
                    .map(child -> ageOf(child.getBirthYear(), child.getAgeBand())).orElse(null);
        }
        if (who.tutorStudentId() != null) {
            return students.findByIdAndTutor_IdAndDeletedAtIsNull(who.tutorStudentId(), who.userId())
                    .map(student -> ageOf(student.getBirthYear(), student.getAgeBand())).orElse(null);
        }
        return null;
    }

    /** 출생연도가 있으면 연 나이, 예전 프로필은 저장된 라벨("6-7", "7세")의 첫 숫자. */
    static Integer ageOf(Integer birthYear, String storedBand) {
        if (birthYear != null) {
            return ChildAge.ageInYears(birthYear);
        }
        Matcher number = FIRST_NUMBER.matcher(Optional.ofNullable(storedBand).orElse(""));
        return number.find() ? Integer.valueOf(number.group()) : null;
    }

    /** 노션 공통 엔진의 세 나이대. 저장된 프로필만 사용하며 발화로 나이를 추측하지 않는다. */
    static String band(Integer age) {
        if (age == null || age < 1 || age > 14) {
            return "UNKNOWN";
        }
        return age <= 5 ? "4-5" : age <= 7 ? "6-7" : "8-9";
    }
}
