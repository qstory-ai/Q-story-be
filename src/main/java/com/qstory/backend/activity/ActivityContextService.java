package com.qstory.backend.activity;

import com.fasterxml.jackson.databind.JsonNode;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.service.StoryContentAssemblyService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Only registered story content is treated as book facts, never client supplied summaries. */
@Service
public class ActivityContextService {
    /** 활동에서 "이야기 끝 다음"을 고르면 오는 장면 id. 마지막 장면 그림을 쓴다. */
    static final String ENDING = "ENDING";

    private final StoryContentAssemblyService content;
    public ActivityContextService(StoryContentAssemblyService content) { this.content = content; }

    /**
     * 장면 목록. imageUrl은 그 장면의 마지막 삽화 주소로, 활동 화면이 기다리는 동안 흐리게 깔아 두는 데 쓴다.
     * 삽화가 없는 장면은 null이라 Map.of 대신 LinkedHashMap을 쓴다.
     */
    public List<Map<String, String>> scenes(String storyId) {
        var result = new ArrayList<Map<String, String>>();
        JsonNode data = content.get(storyId);
        if (data == null) return List.of();
        Map<String, String> assets = sceneArt(data);
        for (JsonNode scene : data.path("generatedContent").path("scenes")) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("id", scene.path("id").asText());
            item.put("title", scene.path("title").asText());
            item.put("imageUrl", lastVisualUrl(scene, assets));
            result.add(Collections.unmodifiableMap(item));
        }
        return Collections.unmodifiableList(result);
    }

    /** 고른 장면의 삽화 주소. ENDING이면 마지막 장면. 모르는 장면이거나 그림이 없으면 null. */
    public String sceneImageUrl(String storyId, String sceneId) {
        if (sceneId == null || sceneId.isBlank()) return null;
        try {
            List<Map<String, String>> scenes = scenes(storyId);
            if (scenes.isEmpty()) return null;
            if (ENDING.equals(sceneId)) return scenes.get(scenes.size() - 1).get("imageUrl");
            return scenes.stream().filter(scene -> sceneId.equals(scene.get("id")))
                    .map(scene -> scene.get("imageUrl")).findFirst().orElse(null);
        } catch (RuntimeException error) {
            return null;
        }
    }

    /** 책 삽화 하나의 주소(slug 예: p29). 없거나 읽지 못하면 null. */
    public String assetUrl(String storyId, String slug) {
        if (slug == null || slug.isBlank()) return null;
        try {
            JsonNode data = content.get(storyId);
            return data == null ? null : sceneArt(data).get(slug);
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static Map<String, String> sceneArt(JsonNode data) {
        Map<String, String> bySlug = new HashMap<>();
        for (JsonNode asset : data.path("packageData").path("assets")) {
            String slug = asset.path("slug").asText("");
            String url = asset.path("url").asText("");
            if (!slug.isBlank() && url.startsWith("http")) bySlug.put(slug, url);
        }
        return bySlug;
    }

    private static String lastVisualUrl(JsonNode scene, Map<String, String> assets) {
        JsonNode visuals = scene.path("visuals");
        for (int i = visuals.size() - 1; i >= 0; i--) {
            String url = assets.get(visuals.path(i).path("assetId").asText(""));
            if (url != null) return url;
        }
        return null;
    }

    /**
     * 책을 읽는 중에 건네는 질문 초대 대사(segment role이 QUESTION_INVITE:로 시작). 독서 전 표지 질문이 이 질문과
     * 겹치지 않게 질문 만들기에 넘긴다. 따옴표는 떼고 비어 있는 줄은 뺀다.
     */
    public List<String> questionInvites(String storyId) {
        JsonNode data = content.get(storyId);
        if (data == null) return List.of();
        var invites = new ArrayList<String>();
        for (JsonNode scene : data.path("generatedContent").path("scenes")) {
            for (JsonNode segment : scene.path("segments")) {
                if (!segment.path("role").asText("").startsWith("QUESTION_INVITE:")) continue;
                String text = segment.path("text").asText("").replace("“", "").replace("”", "").trim();
                if (!text.isBlank()) invites.add(text);
            }
        }
        return List.copyOf(invites);
    }

    /**
     * 활동 AI에 넘기는 책 대본. 줄마다 말한 사람 이름을 붙인다(해설: / 단이: / 두두:).
     * 콘텐츠는 말한 사람을 speaker(DUDU)로, 예전 형식은 speakerId(SLEEP-SPK-DUDU)로 적어서 둘 다 본다.
     * 이름이 빠지면 AI가 단이 말과 두두 말을 구분하지 못해 줄거리를 잘못 이해했다.
     * 책 속 질문 초대(QUESTION_INVITE:)는 이야기에서 일어난 일이 아니라서 뺀다.
     */
    public String facts(StoryManifest story) {
        StringBuilder facts = new StringBuilder(story.title()).append('\n');
        Map<String, String> names = new HashMap<>();
        story.cast().forEach((key, cast) -> {
            names.put(key, cast.displayName());
            if (cast.speakerId() != null) names.put(cast.speakerId(), cast.displayName());
            // 안내자 큐돌이는 책 속 인물이 아니라서 등장인물로 적지 않는다.
            if (!"guide".equals(cast.role())) facts.append("등장인물: ").append(cast.displayName()).append('\n');
        });
        JsonNode data = content.get(story.storyId());
        if (data != null) for (JsonNode scene : data.path("generatedContent").path("scenes")) {
            facts.append("[장면] ").append(scene.path("title").asText()).append('\n');
            for (JsonNode segment : scene.path("segments")) {
                if (!segment.path("text").isTextual()) continue;
                if (segment.path("role").asText("").startsWith("QUESTION_INVITE:")) continue;
                facts.append(speakerName(segment, names)).append(": ").append(segment.path("text").asText()).append('\n');
            }
        }
        if (facts.length() < 200) story.anchors().values().forEach(anchor -> facts.append(anchor.summary()).append('\n'));
        return facts.substring(0, Math.min(facts.length(), 18000));
    }

    static String speakerName(JsonNode segment, Map<String, String> names) {
        String speaker = segment.path("speaker").asText("");
        if (speaker.isBlank()) speaker = segment.path("speakerId").asText("");
        if (speaker.isBlank() || "NARRATOR".equals(speaker) || speaker.endsWith("-NARRATOR")) return "해설";
        return names.getOrDefault(speaker, speaker);
    }
}
