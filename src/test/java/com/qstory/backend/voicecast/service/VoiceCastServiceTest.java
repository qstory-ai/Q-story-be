package com.qstory.backend.voicecast.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.qstory.backend.story.CastEntry;
import org.junit.jupiter.api.Test;

/** 영어 연기 지시문이 낭독 문장에 섞이지 않도록 한다. */
class VoiceCastServiceTest {

    @Test
    void liveSpeechKeepsCastStyleSeparateFromSpokenDialogue() {
        CastEntry gretel = new CastEntry(
                "HG-SPK-GRETEL", "character", "그레텔", "Leda",
                "A perceptive young girl who speaks directly and kindly to the child listening.",
                "Sound youthful, curious, and warm in questions; calm and decisive during the escape.", null);

        var input = VoiceCastService.performanceInput(gretel, " 너는 어떤 방법이 있을 것 같아? ");

        assertThat(input.text()).isEqualTo("너는 어떤 방법이 있을 것 같아?");
        assertThat(input.style()).isEqualTo(gretel.profile() + " " + gretel.direction());
    }

    @Test
    void absentCastDirectionsDoNotBecomeSpokenNulls() {
        CastEntry cast = new CastEntry("QDORI", "character", "큐돌이", "Sulafat", null, " ", null);

        var input = VoiceCastService.performanceInput(cast, "내 로봇 이름은 Happy야!");

        assertThat(input.text()).isEqualTo("내 로봇 이름은 Happy야!");
        assertThat(input.style()).isEmpty();
    }
}
