package com.qstory.backend.winterorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 가정별 일정: 1·3·5·6일 차 공개, 주차별 이야기 공개일, 활동 잠금, 이용권이 없을 때. */
class WinterAdventureServiceTest {

    private final WinterOrderRepository repo = mock(WinterOrderRepository.class);
    private final UUID userId = UUID.randomUUID();

    private WinterAdventureService at(String kstDate) {
        Instant noon = LocalDate.parse(kstDate).atTime(12, 0).atZone(WinterOrderService.KST).toInstant();
        return new WinterAdventureService(repo, List.of("SN", "", "W3"), Clock.fixed(noon, ZoneOffset.UTC));
    }

    private void paid(LocalDate first, WinterOrderStatus status) {
        WinterOrder order = new WinterOrder();
        order.setUserId(userId);
        order.setStatus(status);
        order.setAccessStartsOn(first);
        order.setAccessEndsOn(WinterAdventure.lastDay(first));
        when(repo.findFirstByEventCodeAndUserIdOrderByCreatedAtDesc(anyString(), any())).thenReturn(Optional.of(order));
    }

    @Test
    void stepsOpenOnDaysOneThreeFiveSixOfEachWeek() {
        LocalDate first = LocalDate.of(2027, 1, 13);
        assertEquals(LocalDate.of(2027, 1, 13), WinterAdventure.opensOn(first, 1, WinterAdventure.Step.READ));
        assertEquals(LocalDate.of(2027, 1, 15), WinterAdventure.opensOn(first, 1, WinterAdventure.Step.TALK));
        assertEquals(LocalDate.of(2027, 1, 17), WinterAdventure.opensOn(first, 1, WinterAdventure.Step.CREATE));
        assertEquals(LocalDate.of(2027, 1, 18), WinterAdventure.opensOn(first, 1, WinterAdventure.Step.REVIEW));
        assertEquals(LocalDate.of(2027, 2, 8), WinterAdventure.opensOn(first, 4, WinterAdventure.Step.REVIEW));
        assertEquals(LocalDate.of(2027, 2, 12), WinterAdventure.lastDay(first));
        assertEquals(LocalDate.of(2027, 2, 3), WinterAdventure.lastDay(LocalDate.of(2027, 1, 4)));
        assertEquals(LocalDate.of(2027, 2, 27), WinterAdventure.lastDay(LocalDate.of(2027, 1, 31)));
        assertEquals(LocalDate.of(2027, 1, 4), WinterAdventure.firstDay(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 4)));
    }

    @Test
    void storyOpensFollowTheWeekAndSkipBlankWeeks() {
        paid(LocalDate.of(2027, 1, 13), WinterOrderStatus.PAID);
        Map<String, LocalDate> opens = at("2027-01-14").storyOpens(userId);
        assertEquals(Map.of("SN", LocalDate.of(2027, 1, 13), "W3", LocalDate.of(2027, 1, 27)), opens);
        assertTrue(at("2027-01-14").isAdventureStory("W3"));
        assertFalse(at("2027-01-14").isAdventureStory(""));
        assertFalse(at("2027-01-14").isAdventureStory("HG"));
    }

    @Test
    void lockedUntilTellsWhenAnActivityOpens() {
        paid(LocalDate.of(2027, 1, 13), WinterOrderStatus.REFUND_REQUESTED);
        WinterAdventureService day2 = at("2027-01-14");
        assertEquals(Optional.of(LocalDate.of(2027, 1, 15)), day2.lockedUntil(userId, "SN", WinterAdventure.Step.TALK));
        assertEquals(Optional.empty(), day2.lockedUntil(userId, "SN", WinterAdventure.Step.READ));
        assertEquals(Optional.empty(), at("2027-01-15").lockedUntil(userId, "SN", WinterAdventure.Step.TALK));
        assertEquals(Optional.empty(), day2.lockedUntil(userId, "HG", WinterAdventure.Step.TALK));
    }

    @Test
    void noOpenPassMeansNoScheduleRules() {
        paid(LocalDate.of(2027, 1, 13), WinterOrderStatus.REFUNDED);
        assertTrue(at("2027-01-14").storyOpens(userId).isEmpty());
        paid(LocalDate.of(2027, 1, 4), WinterOrderStatus.PAID);
        assertFalse(at("2027-02-03").storyOpens(userId).isEmpty(), "한 달째 되는 날 전날(2월 3일)까지 열려 있다");
        assertTrue(at("2027-02-04").storyOpens(userId).isEmpty(), "한 달이 지나면 이용권이 닫힌다");
        assertEquals(Optional.empty(), at("2027-02-04").lockedUntil(userId, "SN", WinterAdventure.Step.TALK));
    }

    @Test
    void everyDayAccountsSkipTheWaitButStillNeedAPass() {
        LocalDate first = LocalDate.of(2027, 1, 13);
        Instant noon = LocalDate.of(2027, 1, 13).atTime(12, 0).atZone(WinterOrderService.KST).toInstant();
        WinterAdventureService open = new WinterAdventureService(repo, List.of("SN", "", "W3"),
                Clock.fixed(noon, ZoneOffset.UTC), id -> id.equals(userId));

        when(repo.findFirstByEventCodeAndUserIdOrderByCreatedAtDesc(anyString(), any())).thenReturn(Optional.empty());
        assertTrue(open.storyOpens(userId).isEmpty(), "이용권이 없으면 요일 잠금을 풀어도 안 열린다");

        paid(first, WinterOrderStatus.PAID);
        assertTrue(open.opensEveryDay(userId));
        assertFalse(open.opensEveryDay(UUID.randomUUID()));
        assertFalse(open.opensEveryDay(null));
        assertEquals(Optional.empty(), open.lockedUntil(userId, "W3", WinterAdventure.Step.REVIEW));
        assertEquals(Map.of("SN", first, "W3", first), open.storyOpens(userId), "아직 안 온 공개일은 오늘로 당긴다");
        WinterOrderDtos.Schedule schedule = open.schedule(open.openPass(userId).orElseThrow());
        assertTrue(schedule.weeks().stream().allMatch(w -> w.steps().stream().allMatch(WinterOrderDtos.ScheduleStep::open)));
        assertEquals(null, schedule.next());
        assertEquals(LocalDate.of(2027, 2, 8), schedule.weeks().get(3).steps().get(3).opensOn(), "원래 날짜는 그대로 보여 준다");

        assertEquals(Optional.of(LocalDate.of(2027, 1, 27)),
                at("2027-01-13").lockedUntil(userId, "W3", WinterAdventure.Step.READ), "기본은 그대로 날짜를 기다린다");
    }
}
