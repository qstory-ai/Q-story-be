package com.qstory.backend.adminmail;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 1월 4일 할인 구매 안내(MAIL-04)를 그날 아침에 자동으로 보낸다.
 *
 * <p>qstory.winter-guide.auto-send.enabled가 true인 서버에서만 돈다. application.yml은 false, application-prod.yml이 true라
 * 운영 서버만 보낸다. 9시부터 11시 50분까지 10분마다 깨어나되 send-date(한국 날짜)가 아니면 그냥 넘어간다.
 * 보낸 기록(mail_campaign의 WINTER_PREREG_PURCHASE)이 있으면 sendGuideAutomatically가 아무것도 하지 않으니
 * 첫 번째 성공 뒤에는 조용하다. 배포 중이었거나 다른 단체 메일이 보내는 중이라 실패하면 다음 10분에 다시 해 본다.
 */
@Component
public class WinterPurchaseGuideScheduler {

    private static final Logger log = LoggerFactory.getLogger(WinterPurchaseGuideScheduler.class);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final SystemMailAdminService service;
    private final boolean enabled;
    private final LocalDate sendDate;
    private final Clock clock;

    @Autowired
    public WinterPurchaseGuideScheduler(SystemMailAdminService service,
            @Value("${qstory.winter-guide.auto-send.enabled:false}") boolean enabled,
            @Value("${qstory.winter-guide.auto-send.date:2027-01-04}") String sendDate) {
        this(service, enabled, LocalDate.parse(sendDate), Clock.system(SEOUL));
    }

    WinterPurchaseGuideScheduler(SystemMailAdminService service, boolean enabled, LocalDate sendDate, Clock clock) {
        this.service = service;
        this.enabled = enabled;
        this.sendDate = sendDate;
        this.clock = clock;
    }

    @Scheduled(cron = "${qstory.winter-guide.auto-send.cron:0 0/10 9-11 * * *}", zone = "Asia/Seoul")
    public void run() {
        if (!enabled || !LocalDate.now(clock.withZone(SEOUL)).equals(sendDate)) return;
        try {
            AdminMailService.Started started = service.sendGuideAutomatically();
            if (started != null) {
                log.info("winter-guide.auto-send started campaign={} recipients={}", started.id(), started.recipientCount());
            }
        } catch (RuntimeException e) {
            log.error("winter-guide.auto-send failed, retry in 10 minutes: {}", e.getMessage());
        }
    }
}
