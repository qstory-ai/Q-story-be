package com.qstory.backend.acquisition;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 가입한 계정의 첫 유입 경로를 남긴다(db/schema 176). 계정마다 한 번만 남고 다시 보내도 바뀌지 않는다.
 * utm 값은 홍보 링크에 직접 붙인 짧은 이름이라 영문·숫자·한글과 - _ . 만 받고 80자로 자른다.
 */
@Service
public class AcquisitionService {

    public record Input(String betaSessionId, String utmSource, String utmMedium, String utmCampaign, String utmContent,
                        String firstSeenAt) {}

    record Utm(String source, String medium, String campaign, String content) {
        static final Utm EMPTY = new Utm(null, null, null, null);

        boolean isEmpty() {
            return source == null && medium == null && campaign == null && content == null;
        }
    }

    static final int MAX_LENGTH = 80;
    private static final Pattern ALLOWED = Pattern.compile("[^0-9A-Za-z가-힣._-]");
    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$");

    private final AcquisitionRepository repository;
    private final Clock clock;

    // 앱에는 Clock 빈이 없다. 테스트만 시계를 넣는다(AdminRecordsService와 같은 모양).
    @Autowired
    public AcquisitionService(AcquisitionRepository repository) {
        this(repository, Clock.systemUTC());
    }

    AcquisitionService(AcquisitionRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public void record(UUID userId, Input input) {
        if (repository.exists(userId)) return;
        Input in = input == null ? new Input(null, null, null, null, null, null) : input;
        UUID sessionId = sessionId(in.betaSessionId());
        Utm utm = new Utm(clean(in.utmSource()), clean(in.utmMedium()), clean(in.utmCampaign()), clean(in.utmContent()));
        // 앱에서 utm을 잃었어도(다른 기기 저장소 등) 같은 통계 세션에 랜딩이 남긴 utm이 있으면 그걸 쓴다.
        if (utm.source() == null && sessionId != null) {
            Utm fromSession = repository.sessionUtm(sessionId);
            if (fromSession != null && !fromSession.isEmpty()) utm = fromSession;
        }
        if (utm.source() == null) utm = Utm.EMPTY; // source 없이 다른 값만 있으면 출처를 알 수 없어 직접 방문으로 본다
        repository.insertIfAbsent(userId, sessionId, utm, firstSeenAt(in.firstSeenAt()), clock.instant());
    }

    static String clean(String value) {
        if (value == null) return null;
        String cleaned = ALLOWED.matcher(value.trim()).replaceAll("");
        if (cleaned.length() > MAX_LENGTH) cleaned = cleaned.substring(0, MAX_LENGTH);
        return cleaned.isEmpty() ? null : cleaned.toLowerCase();
    }

    static UUID sessionId(String value) {
        return value != null && UUID_PATTERN.matcher(value).matches() ? UUID.fromString(value) : null;
    }

    /** 처음 본 시각. 미래이거나 1년보다 오래됐거나 읽을 수 없으면 버린다. */
    Instant firstSeenAt(String value) {
        if (value == null) return null;
        try {
            Instant at = Instant.parse(value);
            Instant now = clock.instant();
            return at.isAfter(now) || at.isBefore(now.minusSeconds(366L * 24 * 3600)) ? null : at;
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
