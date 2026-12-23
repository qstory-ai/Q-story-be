package com.qstory.backend.config;

import java.util.concurrent.Executor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * LiveBranchExecutionWorker 전용 비동기 실행기 - LLM/이미지 생성을 아이 응답 경로 밖에서 처리한다.
 *
 * <p>run()은 family당 서브 작업을 최대 3개 제출하고 {@code CompletableFuture.join()}으로 기다린다.
 * 두 작업을 같은 풀에서 돌리면 데드락이 난다: 동시 job 수가 corePoolSize에 닿으면 core 스레드 전부가
 * join()에 블록되고, ThreadPoolExecutor는 큐가 가득 차야만 스레드를 늘리므로 큐에 쌓인 서브 작업을
 * 실행할 스레드가 남지 않는다. 그래서 오케스트레이션(liveBranchExecutor)과 서브 작업
 * (liveBranchSubtaskExecutor)을 서로 다른 풀로 둔다.
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean
    public Executor liveBranchExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("live-branch-");
        // 배포/셧다운 중간에 생성이 끊겨 "유령" 상태로 남는 job을 줄인다 - 그래도 완전히 막지는
        // 못하므로 LiveBranchStaleJobReaper가 마지막 안전망으로 남는다.
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.initialize();
        return executor;
    }

    /** LiveBranchExecutionWorker.run()이 join()으로 기다리는 family별 서브 작업 전용 풀 - job 하나당 최대 3개. */
    @Bean
    public Executor liveBranchSubtaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(8);
        executor.setMaxPoolSize(16);
        executor.setQueueCapacity(40);
        executor.setThreadNamePrefix("live-branch-sub-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.initialize();
        return executor;
    }

    /**
     * 시도 장면 막힘 그림(RealtimeImageService.generateAsync) 전용 풀 - Higgsfield 제출·대기·올리기가 20~50초라 아이 응답 경로 밖에서
     * 돈다. 대기열이 차면 그 그림은 FAILED가 아니라 아예 시작하지 못하고 예외가 나므로, 호출자가 잡아서 미리 만든 그림으로 간다.
     */
    @Bean
    public Executor realtimeImageExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("realtime-image-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /**
     * 앱 푸시(FCM) 발송 전용 풀 - PushDispatcher가 알림 트랜잭션 커밋 뒤에 넘긴다. 알림을 만든 요청이 FCM 응답을
     * 기다리지 않게 한다. 대기열이 차면 그 푸시는 버리고 fcm.send-failed reason=queue-full을 남긴다(인앱 알림은 이미 저장돼 있다).
     */
    @Bean
    public Executor pushExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("fcm-push-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }

    /**
     * 꼬마 기자단 기사 PDF 메일 발송 전용 풀(ActivityReportMailService). 활동 마치기 요청이 SMTP 응답을 기다리지 않게 한다.
     * 대기열이 차면 그 메일은 FAILED(queue-full)로 남는다.
     */
    @Bean
    public Executor reportMailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("report-mail-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /**
     * 비밀번호 재설정 메일 전용 풀(PasswordResetMailService). 재설정 요청 응답이 SMTP를 기다리지 않게 한다.
     * 대기열이 차면 그 메일은 버리고 password-reset.mail-failed reason=queue-full을 남긴다(사용자는 다시 요청하면 된다).
     */
    @Bean
    public Executor authMailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("auth-mail-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        executor.initialize();
        return executor;
    }

    /**
     * 관리자 화면 회원 메일 한 번에 보내기 전용 풀(AdminMailService). 한 통씩 0.1초 간격으로 오래 돌기 때문에 기사 PDF·계정 메일 풀과 나눈다.
     * 한 번에 하나만 돈다(서비스가 보내는 중이면 새로 시작하지 않는다).
     */
    @Bean
    public Executor adminMailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(5);
        executor.setThreadNamePrefix("admin-mail-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /**
     * 관리자 화면 앱 알림 한 번에 보내기 전용 풀(AdminNoticeService). 한 사람씩 0.05초 간격으로 돌아서 회원 메일 풀과 나눈다.
     * 한 번에 하나만 돈다(서비스가 보내는 중이면 새로 시작하지 않는다).
     */
    @Bean
    public Executor adminNoticeExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(5);
        executor.setThreadNamePrefix("admin-notice-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /**
     * 가입 인증 코드 메일 전용 풀(EmailVerificationService). 화면은 메일을 기다리지 않고 바로 다음으로 간다.
     * SMTP가 멈춰도 다른 메일 풀과 요청 스레드를 잡지 않게 따로 둔다.
     */
    @Bean
    public Executor accountMailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("account-mail-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
