package com.qstory.backend.winteradventure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.winterorder.WinterAdventure;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 하다 만 모험: 저장 · 덮어쓰기, 마친 뒤의 옛 기록, 남의 아이, 크기 제한. */
class WinterAdventureDraftServiceTest {

    private final WinterAdventureDraftRepository drafts = mock(WinterAdventureDraftRepository.class);
    private final WinterAdventureStepRepository steps = mock(WinterAdventureStepRepository.class);
    private final ChildRepository children = mock(ChildRepository.class);
    private final Instant now = Instant.parse("2027-01-06T03:00:00Z");
    private final WinterAdventureDraftService service = new WinterAdventureDraftService(
            drafts, steps, children, new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC));

    private final UUID userId = UUID.randomUUID();
    private final UUID childId = UUID.randomUUID();
    private Child child;

    @BeforeEach
    void setUp() {
        child = new Child();
        child.setId(childId);
        when(children.findByIdAndParent_Id(childId, userId)).thenReturn(Optional.of(child));
        when(drafts.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private WinterAdventureDraft draft(Instant at) {
        return WinterAdventureDraft.builder().child(child).week(1).step(WinterAdventure.Step.CREATE)
                .payload(Map.of("screen", "fri-05")).updatedAt(at).build();
    }

    @Test
    void savesAndOverwritesTheSameRow() {
        WinterAdventureDraft old = draft(now.minusSeconds(60));
        when(drafts.findByChild_IdAndWeekAndStep(childId, 1, WinterAdventure.Step.CREATE)).thenReturn(Optional.of(old));

        var saved = service.save(userId, childId, 1, "create",
                new WinterAdventureDtos.DraftRequest(Map.of("screen", "fri-06")));

        assertEquals("fri-06", saved.payload().get("screen"));
        assertEquals(now, saved.updatedAt());
        assertEquals(now, old.getUpdatedAt());
    }

    @Test
    void returnsTheDraftWhenNotFinishedAfterIt() {
        when(drafts.findByChild_IdAndWeekAndStep(childId, 1, WinterAdventure.Step.CREATE))
                .thenReturn(Optional.of(draft(now)));
        WinterAdventureStep done = WinterAdventureStep.builder().updatedAt(now.minusSeconds(3600)).build();
        when(steps.findByChild_IdAndWeekAndStep(childId, 1, WinterAdventure.Step.CREATE)).thenReturn(Optional.of(done));

        var found = service.get(userId, childId, 1, "CREATE");

        assertEquals("fri-05", found.payload().get("screen"));
        verify(drafts, never()).delete(any());
    }

    @Test
    void dropsAnOldDraftOnceTheAdventureWasFinished() {
        WinterAdventureDraft old = draft(now.minusSeconds(3600));
        when(drafts.findByChild_IdAndWeekAndStep(childId, 1, WinterAdventure.Step.CREATE)).thenReturn(Optional.of(old));
        WinterAdventureStep done = WinterAdventureStep.builder().updatedAt(now).build();
        when(steps.findByChild_IdAndWeekAndStep(childId, 1, WinterAdventure.Step.CREATE)).thenReturn(Optional.of(done));

        var found = service.get(userId, childId, 1, "CREATE");

        assertNull(found.payload());
        assertNull(found.updatedAt());
        verify(drafts).delete(old);
    }

    @Test
    void someoneElsesChildIsNotFound() {
        UUID other = UUID.randomUUID();
        assertEquals(404, assertThrows(ApiException.class, () -> service.get(userId, other, 1, "READ")).statusCode());
        assertEquals(404, assertThrows(ApiException.class,
                () -> service.save(userId, other, 1, "READ", new WinterAdventureDtos.DraftRequest(Map.of()))).statusCode());
    }

    @Test
    void rejectsBadWeekStepAndHugePayload() {
        assertThrows(ApiException.class, () -> service.get(userId, childId, 5, "READ"));
        assertThrows(ApiException.class, () -> service.get(userId, childId, 1, "REVIEW"));
        assertThrows(ApiException.class, () -> service.save(userId, childId, 1, "READ", new WinterAdventureDtos.DraftRequest(null)));
        String big = "가".repeat(WinterAdventureDraftService.MAX_PAYLOAD_BYTES);
        assertThrows(ApiException.class,
                () -> service.save(userId, childId, 1, "READ", new WinterAdventureDtos.DraftRequest(Map.of("x", big))));
        verify(drafts, never()).save(any());
    }

    @Test
    void discardIgnoresMissingDraft() {
        when(drafts.findByChild_IdAndWeekAndStep(childId, 2, WinterAdventure.Step.TALK)).thenReturn(Optional.empty());
        service.discard(userId, childId, 2, "talk");
        verify(drafts, never()).delete(any());
    }
}
