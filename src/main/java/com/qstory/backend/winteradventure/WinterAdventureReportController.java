package com.qstory.backend.winteradventure;

import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 그림책 모험대 주간 보호자 리포트(RPT-15). 기록 저장 API(WinterAdventureController)와 따로 둔다. */
@Tag(name = "Winter adventure report", description = "그림책 모험대 주간 보호자 리포트")
@RestController
public class WinterAdventureReportController {

    private final WinterAdventureReportService service;
    private final WinterAdventureInsightsService insights;
    private final CurrentUserResolver currentUserResolver;

    public WinterAdventureReportController(WinterAdventureReportService service, WinterAdventureInsightsService insights,
            CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.insights = insights;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "Weekly parent report of one child",
            description = "{childId, name, week, storyId, startsOn, opensAt, days[{step, opensOn, done, completedAt, payload}], "
                    + "doneCount, insights|null, nextWeek|null}. Opens on day 7 of the week at 09:00 KST: before that "
                    + "403 STORY_NOT_YET_OPEN. 402 without a paid pass, 404 for someone else's child.")
    @GetMapping("/v1/winter-adventure/children/{childId}/weeks/{week}/report")
    public WinterAdventureReportDtos.Report report(@PathVariable UUID childId, @PathVariable int week) {
        return service.report(currentUserResolver.require().userId(), childId, week);
    }

    @Operation(summary = "Admin: save report insights",
            description = "Body {insights: {observations: [...], talk: {...}}}. Managers only. Empty insights hides them again.")
    @PutMapping("/v1/admin/winter-adventure/children/{childId}/weeks/{week}/report")
    public Map<String, Object> saveInsights(@PathVariable UUID childId, @PathVariable int week,
            @RequestBody(required = false) WinterAdventureReportDtos.InsightsRequest request) {
        return service.saveInsights(childId, week, request);
    }

    @Operation(summary = "Admin: generate report insights now",
            description = "Builds insights from the child's records with AI and saves them (source AUTO), overwriting what is "
                    + "there. Managers only. 404 when the week has no records.")
    @PostMapping("/v1/admin/winter-adventure/children/{childId}/weeks/{week}/report/generate")
    public Map<String, Object> generateInsights(@PathVariable UUID childId, @PathVariable int week) {
        return insights.regenerate(childId, week);
    }

    @Operation(summary = "Admin: children with records in a week",
            description = "[{childId, name, steps[{step, completedAt, payload}], insights|null, insightsUpdatedAt|null}]. Managers only.")
    @GetMapping("/v1/admin/winter-adventure/weeks/{week}/reports")
    public List<WinterAdventureInsightsService.AdminRow> adminReports(@PathVariable int week) {
        return insights.adminList(week);
    }
}
