package com.qstory.backend.winteradventure;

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
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 그림책 모험대 주간 보호자 리포트(시안 RPT-15).
 *
 * <ul>
 *   <li>그 주 6일 차(WinterAdventure.Step.REVIEW) 오전 9시(한국 시각)에 열린다. 1월 4일에 시작하면 1월 9일 토요일이다. 그 전이면 403 STORY_NOT_YET_OPEN이다.</li>
 *   <li>이용권을 산 적이 있는 보호자만 본다. 이용 기간이 끝나도 읽힌다. 산 적이 없으면 402다.</li>
 *   <li>요일마다 아이가 남긴 payload(196)를 그대로 싣는다. 화면이 대표 발화와 작품을 골라 그린다.</li>
 *   <li>큐돌이가 발견한 생각과 주말 이야기(insights)는 198에 따로 둔다. 아직 없으면 null이다.</li>
 *   <li>남의 아이 id는 아이가 없을 때와 똑같이 404다.</li>
 * </ul>
 */
@Service
public class WinterAdventureReportService {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalTime OPENS_AT = LocalTime.of(9, 0);
    private static final String[] WEEKDAY = {"월요일", "화요일", "수요일", "목요일", "금요일", "토요일", "일요일"};

    private final WinterAdventureStepRepository steps;
    private final WinterAdventureReportRepository reports;
    private final ChildRepository children;
    private final WinterOrderRepository orders;
    private final WinterAdventureService adventure;
    private final QaAccessService access;
    private final Clock clock;

    @Autowired
    public WinterAdventureReportService(WinterAdventureStepRepository steps, WinterAdventureReportRepository reports,
            ChildRepository children, WinterOrderRepository orders, WinterAdventureService adventure,
            QaAccessService access) {
        this(steps, reports, children, orders, adventure, access, Clock.systemUTC());
    }

    WinterAdventureReportService(WinterAdventureStepRepository steps, WinterAdventureReportRepository reports,
            ChildRepository children, WinterOrderRepository orders, WinterAdventureService adventure,
            QaAccessService access, Clock clock) {
        this.steps = steps;
        this.reports = reports;
        this.children = children;
        this.orders = orders;
        this.adventure = adventure;
        this.access = access;
        this.clock = clock;
    }

    /** week주차 리포트가 열리는 때. 그 주 6일 차(리포트·모험록이 열리는 날) 오전 9시(한국 시각)다. */
    static Instant opensAt(LocalDate firstDay, int week) {
        LocalDate day = WinterAdventure.opensOn(firstDay, week, WinterAdventure.Step.REVIEW);
        return day.atTime(OPENS_AT).atZone(KST).toInstant();
    }

    @Transactional(readOnly = true)
    public WinterAdventureReportDtos.Report report(UUID userId, UUID childId, int week) {
        Child child = requireOwn(userId, childId);
        requireWeek(week);
        WinterOrder order = orders.findFirstByEventCodeAndUserIdOrderByCreatedAtDesc(WinterPreregService.EVENT_CODE, userId)
                .filter(found -> WinterOrderStatus.PASS_OPEN.contains(found.getStatus()) && found.getAccessStartsOn() != null)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.ENTITLEMENT_REQUIRED,
                        "그림책 모험대 이용권이 있어야 볼 수 있어요.", 402));
        LocalDate first = order.getAccessStartsOn();
        Instant opensAt = opensAt(first, week);
        if (clock.instant().isBefore(opensAt) && !adventure.opensEveryDay(userId)) {
            LocalDate day = LocalDate.ofInstant(opensAt, KST);
            throw ApiException.contractError(ErrorCode.STORY_NOT_YET_OPEN,
                    day.getMonthValue() + "월 " + day.getDayOfMonth() + "일 " + WEEKDAY[day.getDayOfWeek().getValue() - 1] + " 오전 9시에 열려요.", 403);
        }

        List<WinterAdventureStep> rows = steps.findByChild_IdInOrderByCompletedAtAsc(List.of(childId)).stream()
                .filter(row -> row.getWeek() == week)
                .toList();
        List<WinterAdventureReportDtos.Day> days = new ArrayList<>();
        for (WinterAdventure.Step step : List.of(WinterAdventure.Step.READ, WinterAdventure.Step.TALK, WinterAdventure.Step.CREATE)) {
            LocalDate opensOn = WinterAdventure.opensOn(first, week, step);
            Optional<WinterAdventureStep> row = rows.stream().filter(item -> item.getStep() == step).findFirst();
            days.add(row
                    .map(found -> new WinterAdventureReportDtos.Day(step, opensOn, true, found.getCompletedAt(), found.getPayload()))
                    .orElseGet(() -> new WinterAdventureReportDtos.Day(step, opensOn, false, null, null)));
        }
        int doneCount = (int) days.stream().filter(WinterAdventureReportDtos.Day::done).count();
        Map<String, Object> insights = reports.findByChild_IdAndWeek(childId, week)
                .map(WinterAdventureReport::getInsights)
                .filter(map -> !map.isEmpty())
                .orElse(null);
        WinterAdventureReportDtos.NextWeek nextWeek = week < WinterAdventure.WEEKS
                ? new WinterAdventureReportDtos.NextWeek(week + 1, WinterAdventure.opensOn(first, week + 1, WinterAdventure.Step.READ))
                : null;
        return new WinterAdventureReportDtos.Report(child.getId(), child.getName(), week, adventure.storyIdOf(week).orElse(null),
                WinterAdventure.opensOn(first, week, WinterAdventure.Step.READ), opensAt, days, doneCount, insights, nextWeek,
                order.getAccessEndsOn() != null ? order.getAccessEndsOn() : WinterAdventure.lastDay(first));
    }

    /** 관리자가 정리 글을 넣거나 바꾼다. 빈 값을 넣으면 화면은 다시 "정리하고 있어요"를 보인다. */
    @Transactional
    public Map<String, Object> saveInsights(UUID childId, int week, WinterAdventureReportDtos.InsightsRequest request) {
        access.requireManager();
        requireWeek(week);
        Child child = children.findById(childId)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "아이 프로필을 찾을 수 없어요.", 404));
        Map<String, Object> insights = request == null || request.insights() == null ? Map.of() : request.insights();
        Instant now = clock.instant();
        WinterAdventureReport row = reports.findByChild_IdAndWeek(childId, week)
                .orElseGet(() -> WinterAdventureReport.builder().child(child).week(week).createdAt(now).build());
        row.setInsights(insights);
        row.setUpdatedAt(now);
        return reports.save(row).getInsights();
    }

    private static void requireWeek(int week) {
        if (week < 1 || week > WinterAdventure.WEEKS) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "week는 1에서 4 사이여야 해요.");
        }
    }

    private Child requireOwn(UUID userId, UUID childId) {
        return Optional.ofNullable(childId)
                .flatMap(id -> children.findByIdAndParent_Id(id, userId))
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "아이 프로필을 찾을 수 없어요.", 404));
    }
}
