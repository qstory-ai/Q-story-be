package com.qstory.backend.realtimeimage;

import static org.assertj.core.api.Assertions.assertThat;

import com.qstory.backend.realtimeimage.entity.RealtimeImage;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RealtimeImageProgressTest {
    private static RealtimeImage image(RealtimeImageStatus status, RealtimeImageStage stage, Instant updatedAt) {
        return RealtimeImage.builder().status(status).stage(stage).updatedAt(updatedAt).build();
    }

    @Test void eachStageHasItsOwnBand() {
        Instant now = Instant.parse("2026-12-01T00:00:00Z");
        assertThat(RealtimeImageProgress.of(image(RealtimeImageStatus.QUEUED, RealtimeImageStage.QUEUED, now), now).percent()).isEqualTo(5);
        assertThat(RealtimeImageProgress.of(image(RealtimeImageStatus.QUEUED, RealtimeImageStage.PROMPT, now), now).percent()).isEqualTo(15);
        assertThat(RealtimeImageProgress.of(image(RealtimeImageStatus.GENERATING, RealtimeImageStage.SAVING, now), now).percent()).isEqualTo(90);
        assertThat(RealtimeImageProgress.of(image(RealtimeImageStatus.READY, RealtimeImageStage.DONE, now), now))
                .isEqualTo(new RealtimeImageProgress.Progress(RealtimeImageStage.DONE, 100));
    }

    @Test void drawingFillsWithElapsedTimeButNeverPasses85() {
        Instant start = Instant.parse("2026-12-01T00:00:00Z");
        var drawing = image(RealtimeImageStatus.GENERATING, RealtimeImageStage.DRAWING, start);
        assertThat(RealtimeImageProgress.of(drawing, start).percent()).isEqualTo(25);
        assertThat(RealtimeImageProgress.of(drawing, start.plusSeconds(20)).percent()).isEqualTo(55);
        assertThat(RealtimeImageProgress.of(drawing, start.plusSeconds(600)).percent()).isEqualTo(85);
    }

    @Test void oldRowsWithoutStageAreGuessedFromStatus() {
        Instant now = Instant.now();
        assertThat(RealtimeImageProgress.of(image(RealtimeImageStatus.GENERATING, null, now), now).stage()).isEqualTo(RealtimeImageStage.DRAWING);
        assertThat(RealtimeImageProgress.of(image(RealtimeImageStatus.QUEUED, null, now), now).stage()).isEqualTo(RealtimeImageStage.QUEUED);
        assertThat(RealtimeImageProgress.of(image(RealtimeImageStatus.READY, null, now), now).stage()).isEqualTo(RealtimeImageStage.DONE);
    }
}
