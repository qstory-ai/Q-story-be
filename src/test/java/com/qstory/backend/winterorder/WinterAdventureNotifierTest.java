package com.qstory.backend.winterorder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WinterAdventureNotifierTest {

    private final WinterOrder order = order(LocalDate.of(2027, 1, 4));

    private static WinterOrder order(LocalDate first) {
        WinterOrder row = new WinterOrder();
        row.setId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        row.setAccessStartsOn(first);
        return row;
    }

    @Test
    void opensReadTalkCreateOnDays135() {
        var mon = WinterAdventureNotifier.noticesFor(order, LocalDate.of(2027, 1, 4));
        assertEquals(1, mon.size());
        assertEquals("adventure-open", mon.get(0).kind());
        assertEquals("1주차 그림책 모험이 열렸어요", mon.get(0).title());
        assertEquals("/library/adventure/1", mon.get(0).href());

        assertEquals("동글이의 편지가 도착했어요", WinterAdventureNotifier.noticesFor(order, LocalDate.of(2027, 1, 6)).get(0).title());
        assertEquals("상상력 연구소가 열렸어요", WinterAdventureNotifier.noticesFor(order, LocalDate.of(2027, 1, 8)).get(0).title());
        assertTrue(WinterAdventureNotifier.noticesFor(order, LocalDate.of(2027, 1, 5)).isEmpty());
    }

    @Test
    void reportOnSixthDayOfEachWeek() {
        // 1월 4일 시작이면 2주차 6일 차는 1월 16일 토요일이다. 7일 차(일요일)에는 보내지 않는다.
        assertTrue(WinterAdventureNotifier.noticesFor(order, LocalDate.of(2027, 1, 17)).isEmpty());
        var sun = WinterAdventureNotifier.noticesFor(order, LocalDate.of(2027, 1, 16));
        assertEquals("adventure-report", sun.get(0).kind());
        assertEquals("2주차 보호자 리포트가 도착했어요", sun.get(0).title());
        assertEquals("/library/adventure/2/report", sun.get(0).href());
        assertEquals("adventure-report:00000000-0000-0000-0000-000000000001:2:REPORT", sun.get(0).dedupKey());
    }

    @Test
    void nothingBeforeStartOrAfterFourWeeks() {
        assertTrue(WinterAdventureNotifier.noticesFor(order, LocalDate.of(2027, 1, 3)).isEmpty());
        assertTrue(WinterAdventureNotifier.noticesFor(order, LocalDate.of(2027, 2, 1)).isEmpty());
    }
}
