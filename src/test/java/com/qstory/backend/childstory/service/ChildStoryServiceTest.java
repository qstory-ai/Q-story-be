package com.qstory.backend.childstory.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.childstory.dto.CreateStoryActivityRequest;
import com.qstory.backend.childstory.dto.ReadingProgressResponse;
import com.qstory.backend.childstory.dto.StoryActivityResponse;
import com.qstory.backend.childstory.dto.UpdateReadingProgressRequest;
import com.qstory.backend.childstory.entity.ChildReadingProgress;
import com.qstory.backend.childstory.entity.ChildStoryActivity;
import com.qstory.backend.childstory.repository.ChildReadingProgressRepository;
import com.qstory.backend.childstory.repository.ChildStoryActivityRepository;
import com.qstory.backend.identity.Role;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.story.StoryAvailability;
import com.qstory.backend.story.StoryCatalogExtras;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.story.service.StoryRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChildStoryServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-30T03:00:00Z");

    private final ChildRepository children = mock(ChildRepository.class);
    private final ChildReadingProgressRepository progress = mock(ChildReadingProgressRepository.class);
    private final ChildStoryActivityRepository activities = mock(ChildStoryActivityRepository.class);
    private final StoryRegistry registry = mock(StoryRegistry.class);
    private final ChildStoryService service = new ChildStoryService(
            children, progress, activities, registry, new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));

    private final CurrentUser parent = new CurrentUser(UUID.randomUUID(), Role.PARENT, null);
    private final UUID childId = UUID.randomUUID();
    private final Child child = mock(Child.class);

    @BeforeEach
    void setUp() {
        when(children.findByIdAndParent_Id(childId, parent.userId())).thenReturn(Optional.of(child));
        when(progress.save(any())).thenAnswer(call -> call.getArgument(0));
        when(activities.save(any())).thenAnswer(call -> call.getArgument(0));
        StoryManifest sleep = story(StoryAvailability.BETA, List.of("PRE_READING", "REPORTER"));
        StoryManifest plain = story(StoryAvailability.BETA, List.of());
        StoryManifest retired = story(StoryAvailability.RETIRED, List.of("REPORTER"));
        when(registry.get("SLEEP")).thenReturn(sleep);
        when(registry.get("HG")).thenReturn(plain);
        when(registry.get("OLD")).thenReturn(retired);
    }

    private static StoryManifest story(String availability, List<String> activityNames) {
        StoryManifest story = mock(StoryManifest.class);
        when(story.availability()).thenReturn(availability);
        when(story.catalog()).thenReturn(new StoryCatalogExtras(null, List.of(), activityNames, List.of()));
        return story;
    }

    @Test
    void firstSaveCreatesInProgressRow() {
        when(progress.findByChild_IdAndStoryId(childId, "SLEEP")).thenReturn(Optional.empty());

        ReadingProgressResponse saved = service.saveProgress(
                parent, childId, "SLEEP", new UpdateReadingProgressRequest("s2", "IN_PROGRESS"));

        assertThat(saved.storyId()).isEqualTo("SLEEP");
        assertThat(saved.sceneId()).isEqualTo("s2");
        assertThat(saved.status()).isEqualTo("IN_PROGRESS");
        assertThat(saved.updatedAt()).isEqualTo(NOW);
        assertThat(saved.completedAt()).isNull();
    }

    @Test
    void completingStampsCompletedAtOnce() {
        Instant first = Instant.parse("2026-11-01T00:00:00Z");
        ChildReadingProgress row = ChildReadingProgress.builder()
                .child(child).storyId("SLEEP").sceneId("s9").status("COMPLETED")
                .startedAt(first).updatedAt(first).completedAt(first).build();
        when(progress.findByChild_IdAndStoryId(childId, "SLEEP")).thenReturn(Optional.of(row));

        ReadingProgressResponse again = service.saveProgress(
                parent, childId, "SLEEP", new UpdateReadingProgressRequest(null, "COMPLETED"));

        assertThat(again.completedAt()).isEqualTo(first);
        assertThat(again.sceneId()).isEqualTo("s9");
        assertThat(again.updatedAt()).isEqualTo(NOW);
    }

    @Test
    void rereadingKeepsCompletedAt() {
        Instant first = Instant.parse("2026-11-01T00:00:00Z");
        ChildReadingProgress row = ChildReadingProgress.builder()
                .child(child).storyId("SLEEP").sceneId("s9").status("COMPLETED")
                .startedAt(first).updatedAt(first).completedAt(first).build();
        when(progress.findByChild_IdAndStoryId(childId, "SLEEP")).thenReturn(Optional.of(row));

        ReadingProgressResponse reread = service.saveProgress(
                parent, childId, "SLEEP", new UpdateReadingProgressRequest("s1", "IN_PROGRESS"));

        assertThat(reread.status()).isEqualTo("IN_PROGRESS");
        assertThat(reread.sceneId()).isEqualTo("s1");
        assertThat(reread.completedAt()).isEqualTo(first);
    }

    @Test
    void rejectsUnknownStatusStoryAndForeignChild() {
        assertThatThrownBy(() -> service.saveProgress(
                parent, childId, "SLEEP", new UpdateReadingProgressRequest("s1", "DONE")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.saveProgress(
                parent, childId, "NOPE", new UpdateReadingProgressRequest("s1", "IN_PROGRESS")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.saveProgress(
                parent, childId, "OLD", new UpdateReadingProgressRequest("s1", "IN_PROGRESS")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.saveProgress(
                parent, childId, "SLEEP", new UpdateReadingProgressRequest("x".repeat(65), "IN_PROGRESS")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.listProgress(parent, UUID.randomUUID()))
                .isInstanceOf(ApiException.class);
        verify(progress, never()).save(any());
    }

    @Test
    void recordsActivityTheStoryOffers() {
        StoryActivityResponse saved = service.recordActivity(
                parent, childId, new CreateStoryActivityRequest("SLEEP", "REPORTER", Map.of("answer", "두두")));

        assertThat(saved.activityType()).isEqualTo("REPORTER");
        assertThat(saved.payload()).containsEntry("answer", "두두");
        assertThat(saved.createdAt()).isEqualTo(NOW);
    }

    @Test
    void nullPayloadIsStoredAsEmptyObject() {
        StoryActivityResponse saved = service.recordActivity(
                parent, childId, new CreateStoryActivityRequest("SLEEP", "PRE_READING", null));

        assertThat(saved.payload()).isEmpty();
    }

    @Test
    void rejectsActivityTheStoryDoesNotOffer() {
        // SLEEP에는 ROBOT이 없고, HG에는 활동이 하나도 없다.
        assertThatThrownBy(() -> service.recordActivity(
                parent, childId, new CreateStoryActivityRequest("SLEEP", "ROBOT", Map.of())))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.recordActivity(
                parent, childId, new CreateStoryActivityRequest("HG", "REPORTER", Map.of())))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.recordActivity(
                parent, childId, new CreateStoryActivityRequest("SLEEP", "reporter", Map.of())))
                .isInstanceOf(ApiException.class);
        verify(activities, never()).save(any(ChildStoryActivity.class));
    }

    @Test
    void rejectsOversizedPayload() {
        Map<String, Object> big = Map.of("text", "가".repeat(6000));

        assertThatThrownBy(() -> service.recordActivity(
                parent, childId, new CreateStoryActivityRequest("SLEEP", "REPORTER", big)))
                .isInstanceOf(ApiException.class);
        verify(activities, never()).save(any(ChildStoryActivity.class));
    }

    @Test
    void listActivitiesFiltersByStoryWhenGiven() {
        service.listActivities(parent, childId, " SLEEP ");
        service.listActivities(parent, childId, null);

        verify(activities).findByChild_IdAndStoryIdOrderByCreatedAtDesc(
                org.mockito.ArgumentMatchers.eq(childId), org.mockito.ArgumentMatchers.eq("SLEEP"), any());
        verify(activities).findByChild_IdOrderByCreatedAtDesc(org.mockito.ArgumentMatchers.eq(childId), any());
    }
}
