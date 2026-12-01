package com.qstory.backend.voicecast.service;

import com.qstory.backend.provider.audio.SpeechInput;
import com.qstory.backend.story.CastEntry;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.service.StoryRegistry;
import org.springframework.stereotype.Service;

/** voice-cast.mjs를 Java로 이식한 버전. */
@Service
public class VoiceCastService {

    private final StoryRegistry registry;

    public VoiceCastService(StoryRegistry registry) {
        this.registry = registry;
    }

    public CastEntry voiceCastForSpeaker(String storyId, String speaker) {
        StoryManifest story = registry.get(storyId);
        if (story == null) {
            return null;
        }
        return story.cast().entrySet().stream()
                .filter(entry -> entry.getKey().equals(speaker) || entry.getValue().speakerId().equals(speaker))
                .map(java.util.Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    /** 캐릭터의 연기 설정을 보존하되, 실제 낭독 문장과 섞지 않는다. */
    public SpeechInput buildGeminiTtsPerformanceInput(String storyId, String speaker, String text) {
        CastEntry cast = voiceCastForSpeaker(storyId, speaker);
        if (cast == null) {
            throw new IllegalStateException("Unknown cast speaker: " + storyId + "/" + speaker);
        }
        return performanceInput(cast, text);
    }

    static SpeechInput performanceInput(CastEntry cast, String text) {
        String style = java.util.stream.Stream.of(cast.profile(), cast.direction())
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .collect(java.util.stream.Collectors.joining(" "));
        return new SpeechInput(text, style);
    }
}
