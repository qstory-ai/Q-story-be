package com.qstory.backend.winterorder;

import com.qstory.backend.adminmail.SystemMail;
import com.qstory.backend.adminmail.SystemMailTemplates;
import com.qstory.backend.identity.service.EmailVerificationMailer;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 모험대 주문 메일 두 통(입금 안내, 이용권 열림). accountMailExecutor에서 보내고 응답은 기다리지 않는다.
 * SMTP가 없거나 주소가 .invalid로 끝나면(탈퇴·테스트 계정) 보내지 않는다. 실패하면 주문 id만 로그에 남긴다.
 */
@Component
public class WinterOrderMailer {

    private static final Logger log = LoggerFactory.getLogger(WinterOrderMailer.class);

    private final EmailVerificationMailer mailer;
    private final SystemMailTemplates templates;
    private final Executor executor;
    private final String webBaseUrl;

    public WinterOrderMailer(EmailVerificationMailer mailer, SystemMailTemplates templates,
            @Qualifier("accountMailExecutor") Executor executor,
            @Value("${QSTORY_WEB_BASE_URL:https://demo.qstory.ai.kr}") String webBaseUrl) {
        this.mailer = mailer;
        this.templates = templates;
        this.executor = executor;
        String base = webBaseUrl == null ? "" : webBaseUrl.trim();
        this.webBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    public void sendPlaced(WinterOrder order, String bankLine) {
        ZonedDateTime deadline = order.getDepositDeadlineAt().atZone(WinterOrderService.KST);
        Map<String, String> values = Map.of("주문번호", order.getOrderNo(), "금액", won(order.getAmount()),
                "계좌", bankLine, "기한", deadline(deadline), "링크", link());
        send(order, SystemMail.WINTER_ORDER_PLACED, values);
    }

    public void sendPaid(WinterOrder order) {
        Map<String, String> values = Map.of("주문번호", order.getOrderNo(), "금액", won(order.getAmount()),
                "기간", period(order.getAccessStartsOn(), order.getAccessEndsOn()), "링크", link());
        send(order, SystemMail.WINTER_ORDER_PAID, values);
    }

    private void send(WinterOrder order, SystemMail kind, Map<String, String> values) {
        String to = order.getAccountEmail();
        if (to == null || to.isBlank() || to.endsWith(".invalid") || !mailer.available()) {
            log.info("winter-order.mail-skipped id={} kind={}", order.getId(), kind);
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    SystemMail.Text mail = templates.render(kind, values);
                    mailer.sendPlain(to, mail.subject(), mail.body());
                    log.info("winter-order.mail-sent id={} kind={}", order.getId(), kind);
                } catch (Exception error) {
                    log.warn("winter-order.mail-failed id={} kind={} reason={}", order.getId(), kind,
                            error.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException rejected) {
            log.warn("winter-order.mail-rejected id={} kind={}", order.getId(), kind);
        }
    }

    String link() {
        return webBaseUrl + "/winter/order";
    }

    static String won(int amount) {
        return String.format("%,d원", amount);
    }

    static String deadline(ZonedDateTime at) {
        int hour = at.getHour();
        String half = hour < 12 ? "오전" : "오후";
        int h12 = hour % 12 == 0 ? 12 : hour % 12;
        String minute = at.getMinute() == 0 ? "" : " " + at.getMinute() + "분";
        return at.getMonthValue() + "월 " + at.getDayOfMonth() + "일 " + half + " " + h12 + "시" + minute;
    }

    static String period(LocalDate from, LocalDate to) {
        return from.getYear() + ". " + from.getMonthValue() + ". " + from.getDayOfMonth() + " ~ " + to.getMonthValue()
                + ". " + to.getDayOfMonth();
    }
}
