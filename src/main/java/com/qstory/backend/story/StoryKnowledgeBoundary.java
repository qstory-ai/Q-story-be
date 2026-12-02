package com.qstory.backend.story;

import java.util.List;

/** 원작 사실이 공개되는 첫 장면과 그 전에 먼저 꺼내지 않을 해결 단서. */
public record StoryKnowledgeBoundary(String revealSceneId, String fact, List<String> hintTerms) {
    public StoryKnowledgeBoundary {
        hintTerms = hintTerms == null ? List.of() : List.copyOf(hintTerms);
    }

    public static List<StoryKnowledgeBoundary> hiddenAt(StoryManifest story, String sceneId) {
        var chapters = story.catalog().chapters();
        int current = chapters.stream().filter(c -> c.sceneId().equals(sceneId))
                .mapToInt(StoryCatalogExtras.Chapter::number).findFirst().orElse(0);
        return story.knowledgeBoundaries().stream().filter(boundary -> {
            int reveal = chapters.stream().filter(c -> c.sceneId().equals(boundary.revealSceneId()))
                    .mapToInt(StoryCatalogExtras.Chapter::number).findFirst().orElse(Integer.MAX_VALUE);
            return current < reveal;
        }).toList();
    }
}
