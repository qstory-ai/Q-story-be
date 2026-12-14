package com.qstory.backend.reportanalysis.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class StoryViewSpeakerTest {

    @Test
    void namesTheCharacterWhoActuallySpokeAndNeverGuesses() throws Exception {
        // QA 12-15: 큐돌이가 물은 말인데 리포트가 "그레텔이 묻자"라고 썼다. 말한 인물은 기록의 speakerId로 찾는다.
        var content = new ObjectMapper().readTree("""
                {"packageData":{"story":{"title":"헨젤과 그레텔"},"cast":{"speakers":{
                  "GUIDE":{"speakerId":"HG-SPK-GUIDE","displayName":"큐돌이"},
                  "GRETEL":{"speakerId":"HG-SPK-GRETEL","displayName":"그레텔"}}}},
                 "generatedContent":{"scenes":[]}}
                """);
        var story = StoryView.of(content);

        assertThat(story.speakerName("HG-SPK-GUIDE")).isEqualTo("큐돌이");
        assertThat(story.speakerName("HG-SPK-GRETEL")).isEqualTo("그레텔");
        assertThat(story.speakerName("HG-SPK-NOBODY")).isNull();
        assertThat(story.speakerName(null)).isNull();
    }
}
