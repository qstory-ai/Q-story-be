package com.qstory.backend.story.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.qstory.backend.story.StoryCatalogExtras;
import com.qstory.backend.story.dto.StoryCatalogEntry;
import java.util.List;
import org.junit.jupiter.api.Test;

class StoryCatalogActivitiesTest {

    private static StoryCatalogEntry.Activities of(List<String> names) {
        return StoryCatalogService.activitiesOf(new StoryCatalogExtras(null, null, names, null));
    }

    @Test
    void emptyWhenStoryHasNoActivities() {
        assertThat(of(null).preReading()).isFalse();
        assertThat(of(null).afterReading()).isEmpty();
    }

    @Test
    void splitsPreReadingFromAfterReadingInEnumOrder() {
        StoryCatalogEntry.Activities activities = of(List.of("ROBOT", "PRE_READING", "REPORTER", "AUTHOR"));

        assertThat(activities.preReading()).isTrue();
        assertThat(activities.afterReading()).containsExactly("reporter", "author", "robot");
    }

    @Test
    void dropsNamesTheServerDoesNotKnow() {
        StoryCatalogEntry.Activities activities = of(List.of("QUIZ", "AUTHOR"));

        assertThat(activities.preReading()).isFalse();
        assertThat(activities.afterReading()).containsExactly("author");
    }
}
