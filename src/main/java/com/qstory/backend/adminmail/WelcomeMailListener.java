package com.qstory.backend.adminmail;

import com.qstory.backend.identity.service.CustomerSignedUpEvent;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 가입이 커밋된 뒤 가입 안내 메일을 보낸다. 가입이 롤백되면 보내지 않는다. 가입 응답이 SMTP를 기다리지 않게 계정 메일 풀(authMailExecutor)로 넘긴다.
 * 관리자 화면에서 가입 안내 메일을 켜 둔 경우에만 실제로 나간다.
 */
@Component
public class WelcomeMailListener {

    private static final Logger log = LoggerFactory.getLogger(WelcomeMailListener.class);

    private final AdminMailService service;
    private final Executor executor;

    public WelcomeMailListener(AdminMailService service, @Qualifier("authMailExecutor") Executor executor) {
        this.service = service;
        this.executor = executor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSignedUp(CustomerSignedUpEvent event) {
        try {
            executor.execute(() -> service.sendWelcome(event.userId()));
        } catch (RejectedExecutionException e) {
            log.warn("admin-mail.welcome-failed reason=queue-full userId={}", event.userId());
        }
    }
}
