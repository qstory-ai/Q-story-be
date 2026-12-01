package com.qstory.backend.realtimeimage;

import com.qstory.backend.realtimeimage.entity.RealtimeImage;
import java.time.Duration;
import java.time.Instant;

/**
 * 폴링 응답의 stage와 percent. stage는 서버가 실제로 하고 있는 단계다.
 * percent는 단계마다 정한 구간 안에서 움직인다. 그리는 동안(DRAWING)은 Higgsfield가 진행률을 주지 않아서
 * 그 단계에 들어간 뒤 지난 시간으로 25에서 85까지 채운다. 85를 넘지 않으므로 다 됐다고 속이지 않는다.
 */
public final class RealtimeImageProgress {
    /** 활동 그림(1k · low)이 보통 그려지는 시간. */
    static final Duration TYPICAL_DRAWING = Duration.ofSeconds(40);

    private RealtimeImageProgress() {}

    public record Progress(RealtimeImageStage stage, int percent) {}

    public static Progress of(RealtimeImage image, Instant now) {
        RealtimeImageStage stage = stageOf(image);
        int percent = switch (stage) {
            case QUEUED -> 5;
            case PROMPT -> 15;
            case DRAWING -> 25 + drawingShare(image.getUpdatedAt(), now);
            case SAVING -> 90;
            case DONE -> 100;
        };
        return new Progress(stage, percent);
    }

    /** 칼럼이 생기기 전 행(stage null)은 status로 짐작한다. */
    static RealtimeImageStage stageOf(RealtimeImage image) {
        if (image.getStatus() == RealtimeImageStatus.READY) return RealtimeImageStage.DONE;
        if (image.getStage() != null) return image.getStage();
        return image.getStatus() == RealtimeImageStatus.GENERATING ? RealtimeImageStage.DRAWING : RealtimeImageStage.QUEUED;
    }

    private static int drawingShare(Instant since, Instant now) {
        if (since == null || now == null) return 0;
        long elapsed = Math.max(0, Duration.between(since, now).toMillis());
        return (int) Math.min(60, elapsed * 60 / TYPICAL_DRAWING.toMillis());
    }
}
