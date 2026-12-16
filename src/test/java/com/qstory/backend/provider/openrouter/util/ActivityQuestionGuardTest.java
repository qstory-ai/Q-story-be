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
        // QA 12-06(#236): dev에서 필터를 지나간 두 질문
        assertThat(ActivityQuestionGuard.previewsFlagMaking("표지를 보면 종이상자 배 뒤쪽에 휴지심처럼 생긴 기둥이 세워져 있어! 저 기둥은 어떤 용도로 쓰려고 세워둔 걸까?", book)).isTrue();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("표지를 보면 기둥에 노란 장갑 같은 게 매달려 있어! 왜 저기에 장갑을 붙여 두었을까?", book)).isTrue();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("해적 깃발이 달려 있네! 아이는 왜 웃고 있을까?", book)).isFalse();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("표지에 나온 종이상자 배에 멋진 해적 깃발이 달려 있네! 이 배에 어떤 이름을 지어 주고 싶어?", book)).isFalse();
    }
    @Test void rejectsFlagDecoratingQuestionsSeenInQa1215() {
        // QA 12-15: 「다른 질문 보기」 15번 중에 나온 두 질문
        assertThat(ActivityQuestionGuard.previewsFlagMaking("노란 양말 같은 깃발이 걸려 있어! 네가 배를 만든다면 깃발 자리에 어떤 물건을 걸고 싶어?", book)).isTrue();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("저 깃발에는 어떤 그림을 그려 넣고 싶어?", book)).isTrue();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("깃발 대신 무엇을 매달면 좋을까?", book)).isTrue();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("너라면 깃발을 무슨 색으로 바꿀래?", book)).isTrue();
        // 깃발을 보기만 하거나 느낌·예측을 묻는 건 괜찮다.
        assertThat(ActivityQuestionGuard.previewsFlagMaking("노란 깃발이 걸려 있네! 이 배는 어디로 떠나는 걸까?", book)).isFalse();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("깃발이 펄럭이는 걸 보니 어떤 기분이 들어?", book)).isFalse();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("깃발에 뭐가 그려져 있어?", book)).isFalse();
        assertThat(ActivityQuestionGuard.previewsFlagMaking("저 깃발에는 어떤 그림을 그려 넣고 싶어?", List.of("이 집에 들어가 볼까?"))).isFalse();
    }
    @Test void flagsStackedModifierAfterAskedQuality() {
        // QA 12-07 헨젤과 그레텔 표지에서 실제로 나온 질문
        assertThat(ActivityQuestionGuard.stacksModifier("만약 네가 저 집에 들어간다면 어떤 맛 맛있는 과자를 제일 먼저 먹어보고 싶어?")).isTrue();
        assertThat(ActivityQuestionGuard.stacksModifier("어떤 색 예쁜 꽃을 심고 싶어?")).isTrue();
        assertThat(ActivityQuestionGuard.stacksModifier("무슨 맛 달콤한 사탕일까?")).isTrue();
        assertThat(ActivityQuestionGuard.stacksModifier("어떤 모양 커다란 창문이 좋아?")).isTrue();
        assertThat(ActivityQuestionGuard.stacksModifier("어떤 맛 과자를 먼저 먹어 보고 싶어?")).isFalse();
        assertThat(ActivityQuestionGuard.stacksModifier("어떤 맛있는 과자를 먼저 먹어 보고 싶어?")).isFalse();
        assertThat(ActivityQuestionGuard.stacksModifier("어떤 맛이 나는 과자일까?")).isFalse();
        assertThat(ActivityQuestionGuard.stacksModifier("어떤 맛 나는 과자일까?")).isFalse();
        assertThat(ActivityQuestionGuard.stacksModifier("어떤 색으로 보이니?")).isFalse();
        assertThat(ActivityQuestionGuard.stacksModifier("어떤 소리 들려?")).isFalse();
        assertThat(ActivityQuestionGuard.stacksModifier(null)).isFalse();
    }
    @Test void punctuationAndWhitespaceCannotBypassExactDuplicateCheck() {
        assertThat(ActivityQuestionGuard.repeats("어떤 기분이 들어？", List.of("어떤  기분이 들어?"))).isTrue();
        assertThat(ActivityQuestionGuard.repeats("어디로 갈까?", List.of("어떤 기분이 들어?"))).isFalse();
    }
}
