package com.qstory.backend.winteradventure;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 주간 리포트 정리 글을 20분마다 채운다. qstory.winter-adventure.insights.enabled가 true인 서버(application-prod.yml)에서만 돈다.
 * 어떤 아이·주차를 고를지는 WinterAdventureInsightsService.refreshStale이 정한다.
 */
@Component
public class WinterAdventureInsightsWorker {

    private static final Logger log = LoggerFactory.getLogger(WinterAdventureInsightsWorker.class);

    private final WinterAdventureInsightsService service;
    private final boolean enabled;

    public WinterAdventureInsightsWorker(WinterAdventureInsightsService service,
            @Value("${qstory.winter-adventure.insights.enabled:false}") boolean enabled) {
        this.service = service;
        this.enabled = enabled;
    }

    @Scheduled(cron = "${qstory.winter-adventure.insights.cron:0 7/20 * * * *}", zone = "Asia/Seoul")
    public void run() {
        if (!enabled) return;
        try {
            int made = service.refreshStale();
            if (made > 0) log.info("winter-adventure.insights made={}", made);
        } catch (RuntimeException e) {
            log.error("winter-adventure.insights failed: {}", e.getMessage());
        }
    }
}
