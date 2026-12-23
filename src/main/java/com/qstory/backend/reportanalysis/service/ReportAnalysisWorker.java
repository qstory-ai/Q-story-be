package com.qstory.backend.reportanalysis.service;

import com.qstory.backend.playsession.service.PlaySessionService;
import com.qstory.backend.story.service.StoryContentAssemblyService;
import com.qstory.backend.storyreport.entity.StoryCompletion;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 리포트 분석 작업을 15초마다 몇 개씩 가져가 만든다(report_analysis). 실패해도 기본 리포트는 그대로 보이고, 분석만
 * FAILED로 남아 "다시 시도"로 다시 넣을 수 있다. 서버 재시작으로 RUNNING에 멈춘 작업은 10분 뒤 다시 가져간다.
 */
@Component
public class ReportAnalysisWorker {

    private static final Logger log = LoggerFactory.getLogger(ReportAnalysisWorker.class);
    static final int BATCH = 3;
    /** 지난번과 비교할 때 볼 같은 아이의 지난 회차 수. */
    static final int HISTORY = 5;

    private final ReportAnalysisStore store;
    private final ReportAnalysisService analysisService;
    private final StoryCompletionRepository completionRepository;
    private final PlaySessionService playSessionService;
    private final StoryContentAssemblyService contentAssemblyService;
    private final TransactionTemplate readOnly;
    /** 읽기 전·후 활동 대화. 없으면(단위 테스트) 읽기 대화만 본다. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ActivityTalkReader activityTalk;

    public ReportAnalysisWorker(
            ReportAnalysisStore store, ReportAnalysisService analysisService,
            StoryCompletionRepository completionRepository, PlaySessionService playSessionService,
            StoryContentAssemblyService contentAssemblyService, TransactionTemplate transactionTemplate) {
        this.store = store;
        this.analysisService = analysisService;
        this.completionRepository = completionRepository;
        this.playSessionService = playSessionService;
        this.contentAssemblyService = contentAssemblyService;
        this.readOnly = new TransactionTemplate(transactionTemplate.getTransactionManager());
        this.readOnly.setReadOnly(true);
    }

    @Scheduled(fixedDelay = 15_000, initialDelay = 30_000)
    public void runPending() {
        List<UUID> claimed;
        try {
            claimed = store.claim(BATCH);
        } catch (RuntimeException error) {
            log.error("report-analysis.claim-failed reason={}", error.toString());
            return;
        }
        for (UUID completionId : claimed) {
            runOne(completionId);
        }
    }

    void runOne(UUID completionId) {
        long startedAt = System.currentTimeMillis();
        try {
            Optional<ReportAnalysisService.Input> input = readOnly.execute(status -> loadInput(completionId));
            if (input == null || input.isEmpty()) {
                store.finish(completionId, "SKIPPED", null, ReportAnalysisService.PROMPT_VERSION, null, "기록 없음");
                return;
            }
            ReportAnalysisService.Analysis analysis = analysisService.analyzeWithModel(input.get());
            Map<String, Object> result = analysis.result();
            // 설정된 모델이 아니라 실제로 답한 모델(예비 모델로 넘어갔으면 그 모델)을 남긴다(Q-67).
            store.finish(completionId, "READY", analysis.modelId(), ReportAnalysisService.PROMPT_VERSION, result, null);
            log.info("report-analysis.ready completion_id={} observations={} duration_ms={}",
                    completionId, ((List<?>) result.get("observations")).size(), System.currentTimeMillis() - startedAt);
        } catch (RuntimeException error) {
            log.warn("report-analysis.failed completion_id={} reason={}", completionId, error.toString());
            store.finish(completionId, "FAILED", analysisService.modelId(), ReportAnalysisService.PROMPT_VERSION, null, error.toString());
        }
    }

    private Optional<ReportAnalysisService.Input> loadInput(UUID completionId) {
        Optional<StoryCompletion> found = completionRepository.findById(completionId);
        if (found.isEmpty()) return Optional.empty();
        StoryCompletion completion = found.get();
        var content = contentAssemblyService.get(completion.getStoryId());
        if (content == null) return Optional.empty();
        // 기록 주인의 회차일 때만 대화를 읽는다(보안 점검 H1).
        List<Map<String, Object>> turns = playSessionService.listTurns(completion.getSessionId(), completion.getUser().getId());
        // 읽기 전·후 활동 대화는 가정 회차만(반·개별 수업 분석은 개인 발화를 쓰지 않는다).
        List<Map<String, Object>> activityTurns = activityTalk == null
                || completion.sessionKind() != com.qstory.backend.storyreport.SessionKind.HOME ? List.of() : activityTalk.forCompletion(
                completion.getSessionId(), completion.getUser().getId(), completion.getStoryId(),
                completion.getChild() == null ? null : completion.getChild().getId(),
                completion.getCompletedAt(), completion.getDurationSeconds());
        return Optional.of(new ReportAnalysisService.Input(
                completion.sessionKind(),
                turns,
                content,
                completion.getReadFromSceneId(),
                completion.getReadThroughSceneId(),
                completion.getChild() == null ? null : completion.getChild().getName(),
                completion.getDurationSeconds(),
                history(completion),
                activityTurns));
    }

    /** 같은 아이의 지난 회차(최근 HISTORY개). 이야기 제목은 꾸러미에서 찾고, 못 찾으면 비운다. */
    private List<ReportAnalysisService.PastSession> history(StoryCompletion completion) {
        if (completion.getChild() == null) return List.of();
        Map<String, String> titles = new HashMap<>();
        return store.history(completion.getId(), HISTORY).stream()
                .map(row -> new ReportAnalysisService.PastSession(
                        titles.computeIfAbsent(row.storyId(), this::titleOf),
                        Math.max(0, Duration.between(row.completedAt(), completion.getCompletedAt()).toDays()),
                        row.questionSummary()))
                .toList();
    }

    private String titleOf(String storyId) {
        var content = contentAssemblyService.get(storyId);
        return content == null ? "" : StoryView.of(content).title();
    }
}
