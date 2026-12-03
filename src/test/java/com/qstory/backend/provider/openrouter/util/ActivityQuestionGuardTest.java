package com.qstory.backend.provider.openrouter.util;
import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class ActivityQuestionGuardTest {
    final List<String> book = List.of("종이 깃발이 자꾸 떨어지네. 너라면 어떻게 해 보고 싶어?");
    @Test void rejectsObservedParaphrasesButAllowsObservation() {
        assertThat(ActivityQuestionGuard.previewsFlagMaking("상자 배 한가운데 휴지심처럼 생긴 기둥에 무엇을 꽂거나 달아 보고 싶어?", book)).isTrue();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("노란색 옷가지가 깃발처럼 달려 있네! 깃발 대신 어떤 물건을 달아 보고 싶어?", book)).isTrue();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("노란 깃발이 달려 있네. 표지를 보니 어떤 기분이 들어?", book)).isFalse();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("깃발은 어떤 색으로 보이니?", book)).isFalse();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("깃발을 달고 있는 배는 어떤 색이니?", book)).isFalse();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("어떤 깃발을 만들고 싶어?", List.of())).isFalse();
    }
    @Test void punctuationAndWhitespaceCannotBypassExactDuplicateCheck() {
        assertThat(ActivityQuestionGuard.repeats("어떤 기분이 들어？", List.of("어떤  기분이 들어?"))).isTrue();
        assertThat(ActivityQuestionGuard.repeats("어디로 갈까?", List.of("어떤 기분이 들어?"))).isFalse();
    }
}
