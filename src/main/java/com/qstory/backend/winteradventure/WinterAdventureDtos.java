package com.qstory.backend.winteradventure;

import com.qstory.backend.winterorder.WinterAdventure;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WinterAdventureDtos {

    private WinterAdventureDtos() {}

    /** 모험을 마쳤다고 알린다. payload는 아이가 한 말과 고른 것이다. 없으면 빈 값으로 둔다. */
    public record CompleteRequest(Integer week, String step, Map<String, Object> payload) {}

    /** 마친 모험 하나. payload는 아이 한 명을 따로 읽을 때만 채운다. */
    public record DoneStep(int week, WinterAdventure.Step step, String storyId, Instant completedAt,
            Map<String, Object> payload) {}

    public record ChildProgress(UUID childId, String name, List<DoneStep> done) {}

    /** 보호자 계정의 아이마다 마친 모험. passOpen=false면 children은 비어 있다. */
    public record Progress(boolean passOpen, List<ChildProgress> children) {}

    /** 하다 만 모험을 저장한다. payload는 화면 위치와 그때까지 한 대답이다. */
    public record DraftRequest(Map<String, Object> payload) {}

    /** 하다 만 모험. 없으면 payload와 updatedAt이 null이다. */
    public record Draft(int week, WinterAdventure.Step step, Map<String, Object> payload, Instant updatedAt) {}
}
