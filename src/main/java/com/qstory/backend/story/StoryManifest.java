package com.qstory.backend.story;

import java.util.Map;

public record StoryManifest(
        String storyId,
        String slug,
        String title,
        String contentVersion,
        String availability,
        String routePromptVersion,
        String routePolicyVersion,
        String responseTextNormalizationVersion,
        Map<String, Anchor> anchors,
        String castVersion,
        Map<String, CastEntry> cast,
        boolean requiresEntitlement,
        String coverImageUrl,
        String description,
        String category,
        StoryCatalogExtras catalog,
        java.util.List<StoryKnowledgeBoundary> knowledgeBoundaries,
        java.time.Instant opensAt) {

    /** 공개일 없이 만든다. 바로 열리는 이야기다. */
    public StoryManifest(
            String storyId, String slug, String title, String contentVersion, String availability,
            String routePromptVersion, String routePolicyVersion, String responseTextNormalizationVersion,
            Map<String, Anchor> anchors, String castVersion, Map<String, CastEntry> cast,
            boolean requiresEntitlement, String coverImageUrl, String description, String category,
            StoryCatalogExtras catalog, java.util.List<StoryKnowledgeBoundary> knowledgeBoundaries) {
        this(storyId, slug, title, contentVersion, availability, routePromptVersion, routePolicyVersion,
                responseTextNormalizationVersion, anchors, castVersion, cast, requiresEntitlement,
                coverImageUrl, description, category, catalog, knowledgeBoundaries, null);
    }

    public StoryManifest(
            String storyId, String slug, String title, String contentVersion, String availability,
            String routePromptVersion, String routePolicyVersion, String responseTextNormalizationVersion,
            Map<String, Anchor> anchors, String castVersion, Map<String, CastEntry> cast,
            boolean requiresEntitlement, String coverImageUrl, String description, String category,
            StoryCatalogExtras catalog) {
        this(storyId, slug, title, contentVersion, availability, routePromptVersion, routePolicyVersion,
                responseTextNormalizationVersion, anchors, castVersion, cast, requiresEntitlement,
                coverImageUrl, description, category, catalog, java.util.List.of());
    }

    /** 서재용 정보 없이 만든다. 파이프라인 테스트처럼 카탈로그를 보지 않는 곳에서 쓴다. */
    public StoryManifest(
            String storyId, String slug, String title, String contentVersion, String availability,
            String routePromptVersion, String routePolicyVersion, String responseTextNormalizationVersion,
            Map<String, Anchor> anchors, String castVersion, Map<String, CastEntry> cast,
            boolean requiresEntitlement, String coverImageUrl, String description, String category) {
        this(storyId, slug, title, contentVersion, availability, routePromptVersion, routePolicyVersion,
                responseTextNormalizationVersion, anchors, castVersion, cast, requiresEntitlement,
                coverImageUrl, description, category, StoryCatalogExtras.EMPTY);
    }

    public StoryManifest {
        catalog = catalog == null ? StoryCatalogExtras.EMPTY : catalog;
        knowledgeBoundaries = knowledgeBoundaries == null ? java.util.List.of() : java.util.List.copyOf(knowledgeBoundaries);
    }
}
