package com.qstory.backend.realtimeimage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.qstory.backend.common.storage.SupabaseStorageClient;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.config.RealtimeImageProperties;
import com.qstory.backend.provider.higgsfield.util.HiggsfieldImageClient;
import com.qstory.backend.realtimeimage.RealtimeImageKind;
import com.qstory.backend.realtimeimage.RealtimeImageStage;
import com.qstory.backend.realtimeimage.RealtimeImageStatus;
import com.qstory.backend.realtimeimage.entity.RealtimeImage;
import com.qstory.backend.realtimeimage.repository.RealtimeImageRepository;
import com.qstory.backend.story.repository.StoryRepository;
import com.qstory.backend.story.repository.StoryVisualReferencePackRepository;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 활동 그림 한 장이 실제 단계(그림 설명 → 그리기 → 올리기 → 끝)를 차례로 남기는지 본다. 화면 진행 칸이 이 값을 그린다. */
class RealtimeImageStageTest {
    private final RealtimeImageRepository repository = mock(RealtimeImageRepository.class);
    private final HiggsfieldImageClient client = mock(HiggsfieldImageClient.class);
    private final SupabaseStorageClient storage = mock(SupabaseStorageClient.class);
    private final List<String> saved = new ArrayList<>();

    private RealtimeImageService service() {
        var config = mock(AppProperties.class);
        var supabase = mock(AppProperties.Supabase.class);
        when(config.supabase()).thenReturn(supabase);
        when(supabase.storyImageBucket()).thenReturn("bucket");
        when(repository.save(any())).thenAnswer(call -> {
            RealtimeImage image = call.getArgument(0);
            saved.add(image.getStatus() + "/" + image.getStage());
            return image;
        });
        var properties = new RealtimeImageProperties(true, "id", "secret", null, null, null, null, null, null, null, null, null);
        return new RealtimeImageService(properties, repository, client, storage, config,
                mock(StoryVisualReferencePackRepository.class), mock(StoryRepository.class), mock(HttpClient.class), Runnable::run);
    }

    private static RealtimeImage reservation() {
        return RealtimeImage.builder().id(UUID.randomUUID()).sessionId(UUID.randomUUID()).storyId("SLEEP")
                .anchorId("ACTIVITY-ROBOT").kind(RealtimeImageKind.ACTIVITY).status(RealtimeImageStatus.QUEUED)
                .stage(RealtimeImageStage.QUEUED).createdAt(Instant.now()).updatedAt(Instant.now()).build();
    }

    @Test void activityImageWalksThroughEveryStage() {
        var service = service();
        when(client.generate(anyString(), anyList(), anyString(), anyLong(), any(), any()))
                .thenReturn(new HiggsfieldImageClient.Image(new byte[] {1, 2, 3}, "image/png", "req"));
        when(storage.upload(anyString(), anyString(), any(), anyString())).thenReturn(true);
        when(storage.publicObjectUrl(anyString(), anyString())).thenReturn("https://cdn/robot.png");
        var image = reservation();

        service.generateAsync(image, () -> "a robot", List.of(), service.activityOptions());

        assertThat(saved).containsExactly("QUEUED/PROMPT", "GENERATING/DRAWING", "GENERATING/SAVING", "READY/DONE");
        assertThat(image.getImageUrl()).isEqualTo("https://cdn/robot.png");
    }

    @Test void failedDrawingKeepsTheStageItStoppedAt() {
        var service = service();
        when(client.generate(anyString(), anyList(), anyString(), anyLong(), any(), any()))
                .thenThrow(new HiggsfieldImageClient.HiggsfieldException("TIMEOUT", "late"));
        var image = reservation();

        service.generateAsync(image, () -> "a robot", List.of(), service.activityOptions());

        assertThat(saved).containsExactly("QUEUED/PROMPT", "GENERATING/DRAWING", "FAILED/DRAWING");
    }
}
