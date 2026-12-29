package com.qstory.backend.winterorder;

import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 이용권이 열린 가정의 모험대 일정(WinterAdventure)을 주문에서 읽어 온다.
 *
 * <p>주차별 이야기는 서버 설정 qstory.winter-adventure.story-ids(쉼표로 1주차부터)다. 아직 없는 주차는 비워 두면 된다.
 * 1일 차는 주문의 access_starts_on이다. 입금 확인 때 정하고 관리자가 바꿀 수 있다(WinterOrderService).
 *
 * <p>이야기 내용 API는 EntitlementService가 이 일정으로 막는다. 대화·창작 활동 API를 새로 만들면 lockedUntil로 막으면 된다.
 *
 * <p>요일 잠금을 안 거는 계정이 있다. 서버 설정 qstory.winter-adventure.open-all-days가 true면 모든 계정(개발 서버용),
 * 아니면 운영 계정, 승인된 QA 계정, QA 공용 테스트 계정만이다. 이용권은 그대로 있어야 하고 날짜만 안 기다린다.
 */
@Service
public class WinterAdventureService {

    private final WinterOrderRepository repository;
    private final List<String> storyIds;
    private final Clock clock;
    private final Predicate<UUID> everyDay;

    @Autowired
    public WinterAdventureService(WinterOrderRepository repository,
            @Value("${qstory.winter-adventure.story-ids:SN}") String storyIds,
            @Value("${qstory.winter-adventure.open-all-days:false}") boolean openAllDays,
            QaAccessService qaAccess) {
        this(repository, parse(storyIds), Clock.systemUTC(), openAllDays ? userId -> true : qaAccess::isQaOrTestAccount);
    }

    WinterAdventureService(WinterOrderRepository repository, List<String> storyIds, Clock clock) {
        this(repository, storyIds, clock, userId -> false);
    }

    WinterAdventureService(WinterOrderRepository repository, List<String> storyIds, Clock clock, Predicate<UUID> everyDay) {
        this.repository = repository;
        this.storyIds = List.copyOf(storyIds);
        this.clock = clock;
        this.everyDay = everyDay;
    }

    static List<String> parse(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split(",")).map(String::trim).toList();
    }

    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), WinterOrderService.KST);
    }

    /** 이 계정은 요일을 안 기다리고 모든 활동이 열리는가. 개발 서버 설정이거나 운영·QA·QA 테스트 계정이면 true. */
    public boolean opensEveryDay(UUID userId) {
        return userId != null && everyDay.test(userId);
    }

    /** opensOn에 열리는 활동이 이 계정에 지금 열렸는가. */
    public boolean isOpen(UUID userId, LocalDate opensOn) {
        return opensEveryDay(userId) || !today().isBefore(opensOn);
    }

    public boolean isAdventureStory(String storyId) {
        return storyId != null && !storyId.isBlank() && storyIds.contains(storyId);
    }

    /** 이 이야기가 몇 주차인지. 모험대 이야기가 아니면 0. */
    int weekOf(String storyId) {
        return isAdventureStory(storyId) ? storyIds.indexOf(storyId) + 1 : 0;
    }

    /** week주차 이야기 id. 아직 정하지 않은 주차면 빈 값이다. */
    public Optional<String> storyIdOf(int week) {
        if (week < 1 || week > storyIds.size()) return Optional.empty();
        String id = storyIds.get(week - 1);
        return id.isBlank() ? Optional.empty() : Optional.of(id);
    }

    /** 오늘 이용권이 열린 이 계정의 주문. 없으면 빈 값이다. */
    public Optional<WinterOrder> openPass(UUID userId) {
        LocalDate today = today();
        return repository.findFirstByEventCodeAndUserIdOrderByCreatedAtDesc(WinterPreregService.EVENT_CODE, userId)
                .filter(order -> passOpen(order, today));
    }

    static boolean passOpen(WinterOrder order, LocalDate today) {
        return WinterOrderStatus.PASS_OPEN.contains(order.getStatus()) && order.getAccessStartsOn() != null
                && !today.isAfter(order.getAccessEndsOn());
    }

    /**
     * 이용권이 열린 보호자에게 모험대 이야기마다 그림책이 열리는 날. 이용권이 없으면 빈 값이다.
     * 서재 목록과 이야기 내용 API가 공통 공개일 대신 이 날짜를 쓴다.
     */
    public Map<String, LocalDate> storyOpens(UUID userId) {
        Optional<WinterOrder> order = openPass(userId);
        if (order.isEmpty()) return Map.of();
        boolean everyDay = opensEveryDay(userId);
        LocalDate today = today();
        Map<String, LocalDate> result = new LinkedHashMap<>();
        for (int i = 0; i < storyIds.size() && i < WinterAdventure.WEEKS; i++) {
            String id = storyIds.get(i);
            if (!id.isBlank()) {
                LocalDate opensOn = WinterAdventure.opensOn(order.get().getAccessStartsOn(), i + 1, WinterAdventure.Step.READ);
                result.put(id, everyDay && today.isBefore(opensOn) ? today : opensOn);
            }
        }
        return result;
    }

    /**
     * 이 활동이 아직 안 열렸으면 열리는 날. 열렸거나 이 계정이 모험대 이용권으로 여는 활동이 아니면 빈 값이다.
     * 새 활동 API는 값이 있으면 403 STORY_NOT_YET_OPEN으로 막는다.
     */
    public Optional<LocalDate> lockedUntil(UUID userId, String storyId, WinterAdventure.Step step) {
        int week = weekOf(storyId);
        if (week == 0 || week > WinterAdventure.WEEKS) return Optional.empty();
        return openPass(userId)
                .map(order -> WinterAdventure.opensOn(order.getAccessStartsOn(), week, step))
                .filter(day -> !isOpen(userId, day));
    }

    /** 보호자 화면이 그리는 4주 일정. next는 다음에 열릴 활동이고 다 열렸으면 null이다. */
    public WinterOrderDtos.Schedule schedule(WinterOrder order) {
        LocalDate today = today();
        LocalDate first = order.getAccessStartsOn();
        boolean everyDay = opensEveryDay(order.getUserId());
        List<WinterOrderDtos.ScheduleWeek> weeks = new ArrayList<>();
        WinterOrderDtos.NextStep next = null;
        for (int week = 1; week <= WinterAdventure.WEEKS; week++) {
            List<WinterOrderDtos.ScheduleStep> steps = new ArrayList<>();
            for (WinterAdventure.Step step : WinterAdventure.Step.values()) {
                LocalDate opensOn = WinterAdventure.opensOn(first, week, step);
                boolean open = everyDay || !today.isBefore(opensOn);
                steps.add(new WinterOrderDtos.ScheduleStep(step, step.label, opensOn, open));
                if (!open && next == null) next = new WinterOrderDtos.NextStep(week, step, step.label, opensOn);
            }
            String storyId = week <= storyIds.size() && !storyIds.get(week - 1).isBlank() ? storyIds.get(week - 1) : null;
            weeks.add(new WinterOrderDtos.ScheduleWeek(week, storyId, steps));
        }
        long day = WinterAdventure.dayNumber(first, today);
        Integer dayNumber = day >= 1 && !today.isAfter(order.getAccessEndsOn()) ? (int) day : null;
        return new WinterOrderDtos.Schedule(first, order.getAccessEndsOn(), today, dayNumber, weeks, next);
    }

    /** 오늘 열린 활동. 관리자 "오늘 몇 일 차" 목록이 쓴다. */
    List<String> openedToday(WinterOrder order) {
        LocalDate today = today();
        List<String> labels = new ArrayList<>();
        for (int week = 1; week <= WinterAdventure.WEEKS; week++) {
            for (WinterAdventure.Step step : WinterAdventure.Step.values()) {
                if (WinterAdventure.opensOn(order.getAccessStartsOn(), week, step).equals(today)) {
                    labels.add(week + "주차 " + step.label);
                }
            }
        }
        return labels;
    }
}
