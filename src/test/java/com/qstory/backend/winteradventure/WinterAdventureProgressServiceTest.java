package com.qstory.backend.winteradventure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.winterorder.WinterAdventure;
import com.qstory.backend.winterorder.WinterAdventureService;
import com.qstory.backend.winterorder.WinterOrder;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 모험 기록: 이용권·요일 잠금, 다시 하기, 남의 아이, 진행 목록. */
class WinterAdventureProgressServiceTest {

    private final WinterAdventureStepRepository steps = mock(WinterAdventureStepRepository.class);
    private final ChildRepository children = mock(ChildRepository.class);
    private final WinterAdventureService adventure = mock(WinterAdventureService.class);
    private final Instant now = Instant.parse("2027-01-06T03:00:00Z");
    private final WinterAdventureProgressService service = new WinterAdventureProgressService(
            steps, children, adventure, new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC));

    private final UUID userId = UUID.randomUUID();
    private final UUID childId = UUID.randomUUID();
    private Child child;

    @BeforeEach
    void setUp() {
        child = new Child();
        child.setId(childId);
        child.setName("아름");
        when(children.findByIdAndParent_Id(childId, userId)).thenReturn(Optional.of(child));
        when(adventure.today()).thenReturn(LocalDate.of(2027, 1, 6));
        when(adventure.storyIdOf(1)).thenReturn(Optional.of("SN"));
        when(steps.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private void passFrom(LocalDate first) {
        WinterOrder order = new WinterOrder();
        order.setAccessStartsOn(first);
        order.setAccessEndsOn(WinterAdventure.lastDay(first));
        when(adventure.openPass(userId)).thenReturn(Optional.of(order));
    }

    private static int status(Runnable call) {
        return assertThrows(ApiException.class, call::run).statusCode();
    }

    @Test
    void firstFinishSavesWhatTheChildSaid() {
        passFrom(LocalDate.of(2027, 1, 4));
        when(steps.findByChild_IdAndWeekAndStep(childId, 1, WinterAdventure.Step.TALK)).thenReturn(Optional.empty());

        var done = service.complete(userId, childId,
                new WinterAdventureDtos.CompleteRequest(1, "TALK", Map.of("answer", "트럭 안이 시원해서")));

        assertEquals(WinterAdventure.Step.TALK, done.step());
        assertEquals("SN", done.storyId());
        assertEquals(now, done.completedAt());
        assertEquals("트럭 안이 시원해서", done.payload().get("answer"));
    }

    @Test
    void doingItAgainKeepsTheFirstFinishTime() {
        passFrom(LocalDate.of(2027, 1, 4));
        Instant first = Instant.parse("2027-01-04T05:00:00Z");
        WinterAdventureStep row = WinterAdventureStep.builder().child(child).week(1).step(WinterAdventure.Step.READ)
                .payload(Map.of("answer", "old")).completedAt(first).updatedAt(first).build();
        when(steps.findByChild_IdAndWeekAndStep(childId, 1, WinterAdventure.Step.READ)).thenReturn(Optional.of(row));

        var done = service.complete(userId, childId, new WinterAdventureDtos.CompleteRequest(1, "READ", Map.of("answer", "new")));

        assertEquals(first, done.completedAt());
        assertEquals("new", done.payload().get("answer"));
        assertEquals(now, row.getUpdatedAt());
    }

    @Test
    void lockedBeforeThatDayAndWithoutAPass() {
        passFrom(LocalDate.of(2027, 1, 4));
        // 1월 4일 시작이면 금요일(CREATE)은 1월 8일에 열린다.
        ApiException early = assertThrows(ApiException.class, () -> service.complete(userId, childId,
                new WinterAdventureDtos.CompleteRequest(1, "CREATE", null)));
        assertEquals(ErrorCode.STORY_NOT_YET_OPEN, early.code());
        assertTrue(early.safeDetail().contains("1월 8일"));

        when(adventure.opensEveryDay(userId)).thenReturn(true);
        when(steps.findByChild_IdAndWeekAndStep(childId, 4, WinterAdventure.Step.CREATE)).thenReturn(Optional.empty());
        assertEquals(WinterAdventure.Step.CREATE, service.complete(userId, childId,
                new WinterAdventureDtos.CompleteRequest(4, "CREATE", null)).step(), "요일 잠금이 없는 계정은 4주차도 바로 연다");
        when(adventure.opensEveryDay(userId)).thenReturn(false);

        when(adventure.openPass(userId)).thenReturn(Optional.empty());
        assertEquals(402, status(() -> service.complete(userId, childId,
                new WinterAdventureDtos.CompleteRequest(1, "READ", null))));
        verify(steps, times(1)).save(any());
    }

    @Test
    void rejectsBadInputAndOtherPeoplesChildren() {
        passFrom(LocalDate.of(2027, 1, 4));
        assertEquals(400, status(() -> service.complete(userId, childId, new WinterAdventureDtos.CompleteRequest(5, "READ", null))));
        assertEquals(400, status(() -> service.complete(userId, childId, new WinterAdventureDtos.CompleteRequest(1, "REVIEW", null))));
        assertEquals(400, status(() -> service.complete(userId, childId, new WinterAdventureDtos.CompleteRequest(null, "READ", null))));
        assertEquals(400, status(() -> service.complete(userId, childId,
                new WinterAdventureDtos.CompleteRequest(1, "READ", Map.of("big", "가".repeat(20_000))))));
        UUID other = UUID.randomUUID();
        when(children.findByIdAndParent_Id(other, userId)).thenReturn(Optional.empty());
        assertEquals(404, status(() -> service.complete(userId, other, new WinterAdventureDtos.CompleteRequest(1, "READ", null))));
    }

    @Test
    void progressListsEveryChildWithoutPayload() {
        passFrom(LocalDate.of(2027, 1, 4));
        Child sibling = new Child();
        sibling.setId(UUID.randomUUID());
        sibling.setName("햇님");
        when(children.findByParent_IdOrderByCreatedAtAsc(userId)).thenReturn(List.of(child, sibling));
        WinterAdventureStep row = WinterAdventureStep.builder().child(child).week(1).step(WinterAdventure.Step.READ)
                .storyId("SN").payload(Map.of("answer", "비밀")).completedAt(now).updatedAt(now).build();
        when(steps.findByChild_IdInOrderByCompletedAtAsc(any())).thenReturn(List.of(row));

        var progress = service.progress(userId);

        assertTrue(progress.passOpen());
        assertEquals(2, progress.children().size());
        assertEquals(1, progress.children().get(0).done().size());
        assertNull(progress.children().get(0).done().get(0).payload());
        assertTrue(progress.children().get(1).done().isEmpty());
    }

    @Test
    void progressIsEmptyWithoutAPass() {
        when(adventure.openPass(userId)).thenReturn(Optional.empty());
        var progress = service.progress(userId);
        assertFalse(progress.passOpen());
        assertTrue(progress.children().isEmpty());
    }
}
