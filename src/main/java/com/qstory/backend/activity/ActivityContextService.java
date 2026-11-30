package com.qstory.backend.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.service.StoryContentAssemblyService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Only registered story content is treated as book facts, never client supplied summaries. */
@Service
public class ActivityContextService {
    private final StoryContentAssemblyService content;
    public ActivityContextService(StoryContentAssemblyService content) { this.content = content; }

    public List<Map<String, String>> scenes(String storyId) {
        var result = new ArrayList<Map<String, String>>();
        JsonNode data = content.get(storyId);
        if (data != null) for (JsonNode scene : data.path("generatedContent").path("scenes")) {
            result.add(Map.of("id", scene.path("id").asText(), "title", scene.path("title").asText()));
        }
        return List.copyOf(result);
    }

    public String facts(StoryManifest story) {
        StringBuilder facts = new StringBuilder(story.title()).append('\n');
        story.cast().values().forEach(cast -> facts.append(cast.speakerId()).append(" = ").append(cast.displayName()).append('\n'));
        JsonNode data = content.get(story.storyId());
        if (data != null) for (JsonNode scene : data.path("generatedContent").path("scenes")) {
            facts.append(scene.path("title").asText()).append('\n');
            for (JsonNode segment : scene.path("segments")) {
                if (segment.path("text").isTextual()) facts.append(segment.path("speakerId").asText())
                        .append(": ").append(segment.path("text").asText()).append('\n');
            }
        }
        if (facts.length() < 200) story.anchors().values().forEach(anchor -> facts.append(anchor.summary()).append('\n'));
        return facts.substring(0, Math.min(facts.length(), 18000));
    }
}
