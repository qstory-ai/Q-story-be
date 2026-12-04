package com.qstory.backend.story.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.qstory.backend.entitlement.service.EntitlementService;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.story.StoryCatalogExtras;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.dto.StoryCatalogEntry;
import com.qstory.backend.story.repository.StoryRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 서재 정렬 값(popularity, publishedAt)이 카탈로그 목록과 단건에 실리는지, 못 읽으면 null로 넘어가는지 본다. */
class StoryCatalogSortStatsTest {

    private final StoryRegistry registry = mock(StoryRegistry.class);
    private final StoryAssetUrls urls = mock(StoryAssetUrls.class);
    private final StoryRepository stories = mock(StoryRepository.class);
    private final EntitlementService entitlement = mock(EntitlementService.class);
    private final StoryCatalogService service =
            new StoryCatalogService(registry, entitlement, urls, stories);

    private static StoryManifest story(String id) {
        return new StoryManifest(id, id.toLowerCase(), id, "v1", "PUBLIC", "p1", "r1", "n1", Map.of(), "c1", Map.of(), !id.equals("HG"),
                null, null, null, new StoryCatalogExtras(null, List.of(), List.of(), List.of()));
    }

    private static StoryRepository.CatalogStats stats(String id, Instant publishedAt, long popularity) {
        return new StoryRepository.CatalogStats() {
            @Override public String getStoryId() { return id; }
            @Override public Instant getPublishedAt() { return publishedAt; }
            @Override public Long getPopularity() { return popularity; }
        };
    }

    @Test
    void listCarriesPopularityAndPublishedAt() {
        when(registry.all()).thenReturn(List.of(story("HG"), story("SLEEP")));
        Instant sleepAt = Instant.parse("2026-11-20T00:00:00Z");
        when(stories.catalogStats()).thenReturn(List.of(
                stats("HG", Instant.parse("2026-10-01T00:00:00Z"), 3), stats("SLEEP", sleepAt, 12)));

        List<StoryCatalogEntry> entries = service.list(null);

        assertThat(entries).extracting(StoryCatalogEntry::storyId).containsExactly("HG", "SLEEP");
        assertThat(entries.get(1).popularity()).isEqualTo(12L);
        assertThat(entries.get(1).publishedAt()).isEqualTo(sleepAt);
        assertThat(entries.get(0).popularity()).isEqualTo(3L);
    }

    @Test
    void getCarriesStatsForThatStory() {
        when(registry.get("SLEEP")).thenReturn(story("SLEEP"));
        when(stories.catalogStats()).thenReturn(List.of(stats("SLEEP", Instant.parse("2026-11-20T00:00:00Z"), 5)));

        assertThat(service.get("SLEEP", null).popularity()).isEqualTo(5L);
    }

    @Test
    void statsFailureLeavesFieldsNullButCatalogStillLoads() {
        when(registry.all()).thenReturn(List.of(story("HG")));
        when(stories.catalogStats()).thenThrow(new IllegalStateException("db down"));
        when(urls.forCover(any(), any())).thenReturn(null);

        List<StoryCatalogEntry> entries = service.list(null);

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).popularity()).isNull();
        assertThat(entries.get(0).publishedAt()).isNull();
    }

    @Test
    void storyWithoutStatsRowGetsNulls() {
        when(registry.all()).thenReturn(List.of(story("NEW")));
        when(stories.catalogStats()).thenReturn(List.of());

        assertThat(service.list(null).get(0).popularity()).isNull();
    }

    @Test
    void listAndDetailExposeOnlyTheCurrentParentsHomeExperience() {
        CurrentUser parent = new CurrentUser(UUID.randomUUID(), Role.PARENT, null);
        when(registry.all()).thenReturn(List.of(story("HG"), story("SLEEP")));
        when(registry.get("SLEEP")).thenReturn(story("SLEEP"));
        when(entitlement.homeExperienceStoryIds(parent)).thenReturn(Set.of("SLEEP"));
        assertThat(service.list(parent)).extracting(StoryCatalogEntry::homeExperienceAvailable).containsExactly(false, true);
        assertThat(service.get("SLEEP", parent).homeExperienceAvailable()).isTrue();
        assertThat(service.get("SLEEP", parent).requiresEntitlement()).isTrue();
        assertThat(service.list(null)).allMatch(entry -> !entry.homeExperienceAvailable());
    }
}
