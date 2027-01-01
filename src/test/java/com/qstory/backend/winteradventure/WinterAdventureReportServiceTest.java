package com.qstory.backend.winteradventure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.winterorder.WinterAdventure;
import com.qstory.backend.winterorder.WinterAdventureService;
import com.qstory.backend.winterorder.WinterOrder;
import com.qstory.backend.winterorder.WinterOrderRepository;
import com.qstory.backend.winterorder.WinterOrderStatus;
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

/** 주간 리포트: 6일 차 오전 9시 잠금, 이용권, 남의 아이, 요일별 기록, 정리 글이 없을 때. */
class WinterAdventureReportServiceTest {

    private final WinterAdventureStepRepository steps = mock(WinterAdventureStepRepository.class);
    private final WinterAdventureReportRepository reports = mock(WinterAdventureReportRepository.class);
    private final ChildRepository children = mock(ChildRepository.class);
    private final WinterOrderRepository orders = mock(WinterOrderRepository.class);
    private final WinterAdventureService adventure = mock(WinterAdventureService.class);
    private final QaAccessService access = mock(QaAccessService.class);

    private final UUID userId = UUID.randomUUID();
    private final UUID childId = UUID.randomUUID();
    private final LocalDate first = LocalDate.of(2027, 1, 4);
    private Child child;

    @BeforeEach
    void setUp() {
        child = new Child();
        child.setId(childId);
        child.setName("아름");
        when(children.findByIdAndParent_Id(childId, userId)).thenReturn(Optional.of(child));
        when(children.findById(childId)).thenReturn(Optional.of(child));
        when(adventure.storyIdOf(1)).thenReturn(Optional.of("SN"));
        when(reports.findByChild_IdAndWeek(any(), anyInt())).thenReturn(Optional.empty());
        when(reports.save(any())).thenAnswer(call -> call.getArgument(0));
        order(WinterOrderStatus.PAID);
    }

    private void order(WinterOrderStatus status) {
        WinterOrder order = new WinterOrder();
        order.setStatus(status);
        order.setAccessStartsOn(first);
        order.setAccessEndsOn(WinterAdventure.lastDay(first));
        when(orders.findFirstByEventCodeAndUserIdOrderByCreatedAtDesc(anyString(), eq(userId))).thenReturn(Optional.of(order));
    }

    private WinterAdventureReportService at(String instant) {
        return new WinterAdventureReportService(steps, reports, children, orders, adventure, access,
                Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    private WinterAdventureStep row(int week, WinterAdventure.Step step, Map<String, Object> payload) {
        return WinterAdventureStep.builder().child(child).week(week).step(step).payload(payload)
                .completedAt(Instant.parse("2027-01-04T01:00:00Z")).build();
    }

    private static ApiException error(Runnable call) {
        return assertThrows(ApiException.class, call::run);
    }

    @Test
    void opensOnSixthDayNineInTheMorningKst() {
        // 1월 4일 시작: 1주차 리포트는 1월 9일 토요일 오전 9시(KST)에 열린다.
        assertEquals(Instant.parse("2027-01-09T00:00:00Z"), WinterAdventureReportService.opensAt(first, 1));
        assertEquals(Instant.parse("2027-01-30T00:00:00Z"), WinterAdventureReportService.opensAt(first, 4));

        ApiException early = error(() -> at("2027-01-08T23:59:00Z").report(userId, childId, 1));
        assertEquals(403, early.statusCode());
        assertEquals(ErrorCode.STORY_NOT_YET_OPEN, early.code());
        assertEquals("1월 9일 토요일 오전 9시에 열려요.", early.getMessage());

        when(adventure.opensEveryDay(userId)).thenReturn(true);
        assertEquals("아름", at("2027-01-04T03:00:00Z").report(userId, childId, 4).name(), "요일 잠금이 없는 계정은 바로 연다");
    }

    @Test
    void carriesEachDayWithWhatTheChildLeft() {
        when(steps.findByChild_IdInOrderByCompletedAtAsc(List.of(childId))).thenReturn(List.of(
                row(1, WinterAdventure.Step.READ, Map.of("highlight", Map.of("text", "나는 아빠랑 눈싸움해!"))),
                row(1, WinterAdventure.Step.CREATE, Map.of("title", "동글이의 수박 수영장")),
                row(2, WinterAdventure.Step.READ, Map.of())));

        var report = at("2027-01-10T00:00:00Z").report(userId, childId, 1);

        assertEquals("아름", report.name());
        assertEquals("SN", report.storyId());
        assertEquals(first, report.startsOn());
        assertEquals(2, report.doneCount());
        assertEquals(3, report.days().size());
        assertTrue(report.days().get(0).done());
        assertFalse(report.days().get(1).done());
        assertNull(report.days().get(1).payload());
        assertEquals(LocalDate.of(2027, 1, 6), report.days().get(1).opensOn());
        assertEquals("동글이의 수박 수영장", report.days().get(2).payload().get("title"));
        assertNull(report.insights());
        assertEquals(2, report.nextWeek().week());
        assertEquals(LocalDate.of(2027, 1, 11), report.nextWeek().opensOn());
        assertEquals(LocalDate.of(2027, 2, 3), report.accessEndsOn(), "남은 모험은 가정별 마지막 이용일까지 할 수 있다");
    }

    @Test
    void stillReadableAfterThePassEndsButNotWithoutOne() {
        when(steps.findByChild_IdInOrderByCompletedAtAsc(List.of(childId))).thenReturn(List.of());
        var report = at("2027-03-01T00:00:00Z").report(userId, childId, 4);
        assertNull(report.nextWeek());
        assertEquals(0, report.doneCount());

        order(WinterOrderStatus.CANCELED);
        assertEquals(402, error(() -> at("2027-03-01T00:00:00Z").report(userId, childId, 4)).statusCode());
    }

    @Test
    void someoneElsesChildLooksMissing() {
        UUID other = UUID.randomUUID();
        when(children.findByIdAndParent_Id(other, userId)).thenReturn(Optional.empty());
        assertEquals(404, error(() -> at("2027-01-10T00:00:00Z").report(userId, other, 1)).statusCode());
        assertEquals(400, error(() -> at("2027-01-10T00:00:00Z").report(userId, childId, 5)).statusCode());
    }

    @Test
    void savedInsightsShowUpAndOnlyManagersSaveThem() {
        var saved = at("2027-01-10T00:00:00Z").saveInsights(childId, 1,
                new WinterAdventureReportDtos.InsightsRequest(Map.of("observations", List.of())));
        assertTrue(saved.containsKey("observations"));
        verify(access).requireManager();

        doThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "no", 403)).when(access).requireManager();
        assertEquals(403, error(() -> at("2027-01-10T00:00:00Z").saveInsights(childId, 1, null)).statusCode());
        verify(reports, never()).findByChild_IdAndWeek(childId, 2);
    }
}
