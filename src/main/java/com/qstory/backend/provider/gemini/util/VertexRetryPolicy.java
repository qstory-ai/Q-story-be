package com.qstory.backend.provider.gemini.util;

import com.qstory.backend.common.util.RequestDeadline;
import java.net.http.HttpHeaders;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/** Standard PayGo의 일시적 용량 부족만 요청 시간 안에서 재시도한다. */
final class VertexRetryPolicy {
    static final int MAX_ATTEMPTS = 3;

    private VertexRetryPolicy() {}

    /** -1이면 재시도하지 않는다. Retry-After가 남은 요청 시간보다 길어도 바로 실패를 반환한다. */
    static long delayMillis(int status, HttpHeaders headers, int attempt, RequestDeadline deadline) {
        if (attempt + 1 >= MAX_ATTEMPTS || (status != 429 && status != 500 && status != 502
                && status != 503 && status != 504)) {
            return -1;
        }
        long delay = (500L << attempt) + ThreadLocalRandom.current().nextLong(251);
        String retryAfter = headers.firstValue("Retry-After").orElse("");
        if (!retryAfter.isBlank()) {
            try {
                long millis = retryAfter.matches("[0-9]+")
                        ? Math.multiplyExact(Long.parseLong(retryAfter), 1_000L)
                        : Duration.between(Instant.now(), ZonedDateTime.parse(retryAfter,
                                DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).toMillis();
                delay = Math.max(delay, millis);
            } catch (RuntimeException ignored) {
                // 잘못된 Retry-After는 지수 백오프를 사용한다.
            }
        }
        return delay < deadline.remaining().toMillis() - 100 ? delay : -1;
    }
}
