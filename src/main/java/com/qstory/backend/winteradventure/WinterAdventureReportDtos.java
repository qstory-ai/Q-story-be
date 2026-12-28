package com.qstory.backend.winteradventure;

import com.qstory.backend.winterorder.WinterAdventure;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WinterAdventureReportDtos {

    private WinterAdventureReportDtos() {}

    /** 그 주 요일 모험 하나. 안 했으면 done=false이고 completedAt과 payload가 비어 있다. */
    public record Day(WinterAdventure.Step step, LocalDate opensOn, boolean done, Instant completedAt,
            Map<String, Object> payload) {}

    /**
     * 주간 보호자 리포트. insights는 아직 정리하지 않았으면 null이다.
     * nextWeek는 다음 주차가 없으면(4주차) null이다.
     */
    public record Report(UUID childId, String name, int week, String storyId, LocalDate startsOn, Instant opensAt,
            List<Day> days, int doneCount, Map<String, Object> insights, NextWeek nextWeek) {}

    public record NextWeek(int week, LocalDate opensOn) {}

    /** 관리자가 정리 글을 넣는다. observations, talk 같은 키를 그대로 저장한다. */
    public record InsightsRequest(Map<String, Object> insights) {}
}
