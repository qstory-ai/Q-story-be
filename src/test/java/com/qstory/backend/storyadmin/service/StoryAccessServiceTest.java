package com.qstory.backend.storyadmin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.story.entity.Story;
import com.qstory.backend.story.repository.StoryRepository;
import com.qstory.backend.storyadmin.dto.StoryAccessRequest;
import com.qstory.backend.storyadmin.dto.StoryAccessView;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class StoryAccessServiceTest {

    private final StoryRepository repository = mock(StoryRepository.class);
    private final StoryAccessService service = new StoryAccessService(repository);

    private Story story() {
        Story story = new Story();
        story.setId("SN");
        when(repository.findById("SN")).thenReturn(Optional.of(story));
        return story;
    }

    @Test
    void setsDateAndLock() {
        Story story = story();
        StoryAccessView view = service.update("SN", new StoryAccessRequest(true, "2027-01-04T00:00:00+09:00"), "staff");
        assertTrue(view.requiresEntitlement());
        assertEquals(Instant.parse("2027-01-03T15:00:00Z"), view.opensAt());
        assertEquals(Instant.parse("2027-01-03T15:00:00Z"), story.getOpensAt());
        verify(repository).save(story);
    }

    @Test
    void emptyDateOpensNow() {
        Story story = story();
        story.setOpensAt(Instant.parse("2027-01-03T15:00:00Z"));
        StoryAccessView view = service.update("SN", new StoryAccessRequest(false, ""), "staff");
        assertNull(view.opensAt());
        assertFalse(view.requiresEntitlement());
    }

    @Test
    void rejectsDateWithoutOffsetAndMissingLock() {
        Story story = story();
        assertThrows(ApiException.class, () -> service.update("SN", new StoryAccessRequest(true, "2027-01-04T00:00:00"), "staff"));
        assertThrows(ApiException.class, () -> service.update("SN", new StoryAccessRequest(null, null), "staff"));
        verify(repository, never()).save(story);
    }

    @Test
    void unknownStoryIs404() {
        when(repository.findById("NOPE")).thenReturn(Optional.empty());
        ApiException error = assertThrows(ApiException.class, () -> service.get("NOPE"));
        assertEquals(404, error.statusCode());
    }
}
