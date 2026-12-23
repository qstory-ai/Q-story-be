package com.qstory.backend.reportanalysis.service;

import com.qstory.backend.playsession.service.PlaySessionService;
import com.qstory.backend.storyreport.SessionKind;
import com.qstory.backend.story.service.StoryContentAssemblyService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 데모 리포트 분석(demo_report_analysis)을 3초마다 가져가 만든다 - 아이와 부모가 리포트 화면을 보고 있는 동안이라
 * 계정 리포트(15초마다)보다 자주 본다. 분석 방법은 계정 리포트와 같다(ReportAnalysisService).
 */
@Component
public class DemoReportAnalysisWorker {

    private static final Logger log = LoggerFactory.getLogger(DemoReportAnalysisWorker.class);
    static final int BATCH = 3;

    private final DemoReportAnalysisStore store;
    private final ReportAnalysisService analysisService;
    private final PlaySessionService playSessionService;
    private final StoryContentAssemblyService contentAssemblyService;
    /** 무료 체험의 읽기 전·후 활동 대화. 없으면(단위 테스트) 읽기 대화만 본다. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ActivityTalkReader activityTalk;

    public DemoReportAnalysisWorker(
            DemoReportAnalysisStore store, ReportAnalysisService analysisService,
            PlaySessionService playSessionService, StoryContentAssemblyService contentAssemblyService) {
        this.store = store;
        this.analysisService = analysisService;
        this.playSessionService = playSessionService;
        this.contentAssemblyService = contentAssemblyService;
    }

    @Scheduled(fixedDelay = 3_000, initialDelay = 20_000)
    public void runPending() {
        List<UUID> claimed;
        try {
            claimed = store.claim(BATCH);
        } catch (RuntimeException error) {
            log.error("demo-report-analysis.claim-failed reason={}", error.toString());
            return;
        }
        for (UUID sessionId : claimed) {
            runOne(sessionId);
        }
    }

    void runOne(UUID sessionId) {
        long startedAt = System.currentTimeMillis();
        try {
            DemoReportAnalysisStore.Job job = store.job(sessionId);
            List<Map<String, Object>> turns = job == null ? List.of() : playSessionService.listAnonymousTurns(sessionId);
            // 체험 회차면 같은 체험의 읽기 전·후 활동 대화도 함께 본다. 데모(체험 아님)면 비어 있다.
            List<Map<String, Object>> activityTurns = job == null || activityTalk == null ? List.of()
                    : activityTalk.forAnonymousTrial(sessionId);
            var content = job == null ? null : contentAssemblyService.get(job.storyId());
            // 읽기 대화가 없어도 활동에서 나눈 말이 있으면 분석한다(QA 12-23).
            if (job == null || content == null || (turns.isEmpty() && activityTurns.isEmpty())) {
                store.finish(sessionId, "SKIPPED", null, ReportAnalysisService.PROMPT_VERSION, null, "기록 없음");
                return;
            }
            ReportAnalysisService.Analysis analysis = analysisService.analyzeWithModel(new ReportAnalysisService.Input(
                    SessionKind.HOME, turns, content, job.readFromSceneId(), job.readThroughSceneId(),
                    null, null, List.of(), activityTurns));
            Map<String, Object> result = analysis.result();
            // 설정된 모델이 아니라 실제로 답한 모델(예비 모델로 넘어갔으면 그 모델)을 남긴다(Q-67).
            store.finish(sessionId, "READY", analysis.modelId(), ReportAnalysisService.PROMPT_VERSION, result, null);
            log.info("demo-report-analysis.ready observations={} duration_ms={}",
                    ((List<?>) result.get("observations")).size(), System.currentTimeMillis() - startedAt);
        } catch (RuntimeException error) {
            log.warn("demo-report-analysis.failed reason={}", error.toString());
            store.finish(sessionId, "FAILED", analysisService.modelId(), ReportAnalysisService.PROMPT_VERSION, null, error.toString());
        }
    }
}
