package com.qstory.backend.winterorder;

import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.winterprereg.WinterPreregService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 그림책 모험대 알림(마이페이지 설정 MY-21의 두 스위치).
 *
 * <ul>
 *   <li>모험이 열리는 날: 그 가정의 그림책(1일 차) · 대화(3일 차) · 창작(5일 차)이 열린 날 한 번 알린다.</li>
 *   <li>주간 리포트: 그 주 6일 차(WinterAdventure.Step.REVIEW) 오전 9시에 리포트가 열렸다고 알린다. 리포트 API가 열리는 때와 같다.</li>
 * </ul>
 *
 * 오전 9시부터 밤 9시까지 30분마다 돈다. 같은 날 여러 번 돌아도 dedupKey(주문·주차·활동)로 한 번만 간다.
 * 9시에 서버가 내려가 있었어도 그날 안에 다시 뜨면 보낸다. 끄는 것은 NotificationPublisher가 설정을 보고 건너뛴다.
 */
@Component
public class WinterAdventureNotifier {

    private static final Logger log = LoggerFactory.getLogger(WinterAdventureNotifier.class);
    static final int REPORT_DAY = WinterAdventure.Step.REVIEW.day;

    private final WinterOrderRepository repository;
    private final NotificationPublisher publisher;
    private final TransactionTemplate tx;
    private final Clock clock;

    @Autowired
    public WinterAdventureNotifier(WinterOrderRepository repository, NotificationPublisher publisher, TransactionTemplate tx) {
        this(repository, publisher, tx, Clock.systemUTC());
    }

    WinterAdventureNotifier(WinterOrderRepository repository, NotificationPublisher publisher, TransactionTemplate tx, Clock clock) {
        this.repository = repository;
        this.publisher = publisher;
        this.tx = tx;
        this.clock = clock;
    }

    /** 알림 한 건. href는 앱 안 이동 경로다. */
    record Notice(String kind, String title, String body, String href, String dedupKey) {}

    @Scheduled(cron = "0 0/30 9-21 * * *", zone = "Asia/Seoul")
    public void sendToday() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), WinterOrderService.KST);
        List<WinterOrder> orders = tx.execute(s -> repository.findInUse(WinterPreregService.EVENT_CODE,
                WinterOrderStatus.PASS_OPEN, today));
        if (orders == null || orders.isEmpty()) return;
        int sent = 0;
        for (WinterOrder order : orders) {
            for (Notice notice : noticesFor(order, today)) {
                try {
                    tx.executeWithoutResult(s -> publisher.publish(order.getUserId(), notice.kind(), notice.title(),
                            notice.body(), notice.href(), notice.dedupKey()));
                    sent += 1;
                } catch (RuntimeException e) {
                    log.warn("winter-adventure-notifier.failed order={} key={}", order.getId(), notice.dedupKey(), e);
                }
            }
        }
        if (sent > 0) log.info("winter-adventure-notifier.sent count={} orders={}", sent, orders.size());
    }

    /** 오늘 이 가정에 보낼 알림. 열린 활동이 없고 리포트 날도 아니면 빈 목록이다. */
    static List<Notice> noticesFor(WinterOrder order, LocalDate today) {
        LocalDate first = order.getAccessStartsOn();
        if (first == null) return List.of();
        long day = WinterAdventure.dayNumber(first, today);
        if (day < 1 || day > WinterAdventure.DAYS) return List.of();
        int week = (int) ((day - 1) / 7) + 1;
        int dayOfWeek = (int) ((day - 1) % 7) + 1;
        String key = order.getId() + ":" + week + ":";
        String weekPath = "/library/adventure/" + week;
        if (dayOfWeek == WinterAdventure.Step.READ.day) {
            return List.of(new Notice("adventure-open", week + "주차 그림책 모험이 열렸어요",
                    "아이와 함께 이번 주 그림책을 읽어 보세요.", weekPath, "adventure-open:" + key + "READ"));
        }
        if (dayOfWeek == WinterAdventure.Step.TALK.day) {
            return List.of(new Notice("adventure-open", "동글이의 편지가 도착했어요",
                    "비밀 우체국에서 편지를 열고 이야기를 나눠 보세요.", weekPath, "adventure-open:" + key + "TALK"));
        }
        if (dayOfWeek == WinterAdventure.Step.CREATE.day) {
            return List.of(new Notice("adventure-open", "상상력 연구소가 열렸어요",
                    "동글이에게 선물할 여름을 만들어 보세요.", weekPath, "adventure-open:" + key + "CREATE"));
        }
        if (dayOfWeek == REPORT_DAY) {
            return List.of(new Notice("adventure-report", week + "주차 보호자 리포트가 도착했어요",
                    "이번 주 아이가 한 말과 작품을 모아 두었어요.", weekPath + "/report", "adventure-report:" + key + "REPORT"));
        }
        return List.of();
    }
}
