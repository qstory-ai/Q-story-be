package com.qstory.backend.org.guardiancontact;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 체험 보호자 번호는 문자 한 번을 위한 것이라 30일이 지나면 지운다. 매일 19:35 UTC(한국 새벽 4시 35분). */
@Component
public class TrialGuardianContactRetentionScheduler {
    private static final Logger log = LoggerFactory.getLogger(TrialGuardianContactRetentionScheduler.class);

    private final TrialGuardianContactRepository contacts;

    public TrialGuardianContactRetentionScheduler(TrialGuardianContactRepository contacts) {
        this.contacts = contacts;
    }

    @Scheduled(cron = "0 35 19 * * *", zone = "UTC")
    @Transactional
    public void deleteExpired() {
        int deleted = contacts.deleteAllWithCreatedAtBefore(Instant.now().minus(TrialGuardianContactService.RETENTION));
        if (deleted > 0) log.info("trial-guardian-contact-retention.deleted count={}", deleted);
    }
}
