package com.qstory.backend.activity;

import com.qstory.backend.config.AppProperties;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 활동 세션과 턴도 대화 원장과 같은 보존 기간(qstory.conversation-record.retention-days, 기본 365일)을 따른다.
 * 원장 정리(19:15 UTC) 직후에 돈다. 턴은 on delete cascade로 함께 지워진다.
 */
@Component
public class ActivitySessionRetentionScheduler {
    private static final Logger log = LoggerFactory.getLogger(ActivitySessionRetentionScheduler.class);

    private final ActivitySessionRepository sessions;
    private final AppProperties config;

    public ActivitySessionRetentionScheduler(ActivitySessionRepository sessions, AppProperties config) {
        this.sessions = sessions;
        this.config = config;
    }

    @Scheduled(cron = "0 25 19 * * *", zone = "UTC")
    @Transactional
    public void deleteExpiredSessions() {
        int retentionDays = config.conversationRecord() == null ? 365 : config.conversationRecord().retentionDays();
        if (retentionDays <= 0) return;
        int deleted = sessions.deleteAllWithStartedAtBefore(Instant.now().minus(Duration.ofDays(retentionDays)));
        if (deleted > 0) log.info("activity-session-retention.deleted count={} retentionDays={}", deleted, retentionDays);
    }
}
