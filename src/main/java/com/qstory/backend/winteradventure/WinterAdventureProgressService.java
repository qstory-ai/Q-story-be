package com.qstory.backend.winteradventure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.winterorder.WinterAdventure;
import com.qstory.backend.winterorder.WinterAdventureService;
import com.qstory.backend.winterorder.WinterOrder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 그림책 모험대 아이별 모험 기록(196).
 *
 * <ul>
 *   <li>이용권이 열린 보호자만 쓴다. 없거나 끝났으면 402 ENTITLEMENT_REQUIRED다.</li>
 *   <li>그 주차 그날이 아직 안 됐으면 403 STORY_NOT_YET_OPEN이다. 일정은 WinterAdventureService가 정한다.</li>
 *   <li>같은 모험을 다시 마치면 payload만 바꾼다. 처음 마친 시각은 그대로 둔다.</li>
 *   <li>남의 아이 id는 아이가 없을 때와 똑같이 404다.</li>
 * </ul>
 */
@Service
public class WinterAdventureProgressService {

    /** 한 번의 모험에서 남는 건 짧은 대답 열 개 남짓이다. 넉넉히 잡아도 이 크기를 넘지 않는다. */
    static final int MAX_PAYLOAD_BYTES = 32 * 1024;

    private final WinterAdventureStepRepository steps;
    private final ChildRepository children;
    private final WinterAdventureService adventure;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public WinterAdventureProgressService(WinterAdventureStepRepository steps, ChildRepository children,
            WinterAdventureService adventure, ObjectMapper objectMapper) {
        this(steps, children, adventure, objectMapper, Clock.systemUTC());
    }

    WinterAdventureProgressService(WinterAdventureStepRepository steps, ChildRepository children,
            WinterAdventureService adventure, ObjectMapper objectMapper, Clock clock) {
        this.steps = steps;
        this.children = children;
        this.adventure = adventure;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** 이 계정 아이들이 마친 모험. 홈과 마이페이지가 그린다. payload는 넣지 않는다. */
    @Transactional(readOnly = true)
    public WinterAdventureDtos.Progress progress(UUID userId) {
        if (adventure.openPass(userId).isEmpty()) return new WinterAdventureDtos.Progress(false, List.of());
        List<Child> mine = children.findByParent_IdOrderByCreatedAtAsc(userId);
        Map<UUID, List<WinterAdventureDtos.DoneStep>> byChild = new LinkedHashMap<>();
        mine.forEach(child -> byChild.put(child.getId(), new ArrayList<>()));
        if (!mine.isEmpty()) {
            for (WinterAdventureStep row : steps.findByChild_IdInOrderByCompletedAtAsc(byChild.keySet())) {
                byChild.get(row.getChild().getId()).add(done(row, false));
            }
        }
        List<WinterAdventureDtos.ChildProgress> result = mine.stream()
                .map(child -> new WinterAdventureDtos.ChildProgress(child.getId(), child.getName(), byChild.get(child.getId())))
                .toList();
        return new WinterAdventureDtos.Progress(true, result);
    }

    /** 아이 한 명이 마친 모험과 그때 남긴 내용. 모험록과 리포트가 읽는다. 이용권이 끝나도 볼 수 있다. */
    @Transactional(readOnly = true)
    public WinterAdventureDtos.ChildProgress child(UUID userId, UUID childId) {
        Child child = requireOwn(userId, childId);
        List<WinterAdventureDtos.DoneStep> done = steps.findByChild_IdInOrderByCompletedAtAsc(List.of(childId)).stream()
                .map(row -> done(row, true))
                .toList();
        return new WinterAdventureDtos.ChildProgress(child.getId(), child.getName(), done);
    }

    @Transactional
    public WinterAdventureDtos.DoneStep complete(UUID userId, UUID childId, WinterAdventureDtos.CompleteRequest request) {
        Child child = requireOwn(userId, childId);
        if (request == null || request.week() == null || request.step() == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "week와 step이 필요해요.");
        }
        int week = request.week();
        if (week < 1 || week > WinterAdventure.WEEKS) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "week는 1에서 4 사이여야 해요.");
        }
        WinterAdventure.Step step = parseStep(request.step());
        Map<String, Object> payload = request.payload() == null ? Map.of() : request.payload();
        requirePayloadSize(payload);

        WinterOrder order = adventure.openPass(userId)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.ENTITLEMENT_REQUIRED,
                        "그림책 모험대 이용권이 있어야 열려요.", 402));
        LocalDate opensOn = WinterAdventure.opensOn(order.getAccessStartsOn(), week, step);
        if (adventure.today().isBefore(opensOn) && !adventure.opensEveryDay(userId)) {
            throw ApiException.contractError(ErrorCode.STORY_NOT_YET_OPEN,
                    opensOn.getMonthValue() + "월 " + opensOn.getDayOfMonth() + "일에 열려요.", 403);
        }

        Instant now = clock.instant();
        String storyId = adventure.storyIdOf(week).orElse(null);
        WinterAdventureStep row = steps.findByChild_IdAndWeekAndStep(childId, week, step)
                .orElseGet(() -> WinterAdventureStep.builder()
                        .child(child)
                        .week(week)
                        .step(step)
                        .completedAt(now)
                        .build());
        row.setStoryId(storyId);
        row.setPayload(payload);
        row.setUpdatedAt(now);
        return done(steps.save(row), true);
    }

    static WinterAdventure.Step parseStep(String raw) {
        String name = raw.trim();
        for (WinterAdventure.Step step : WinterAdventure.Step.values()) {
            if (step != WinterAdventure.Step.REVIEW && step.name().equals(name)) return step;
        }
        throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "step은 READ, TALK, CREATE 가운데 하나예요.");
    }

    private Child requireOwn(UUID userId, UUID childId) {
        return Optional.ofNullable(childId)
                .flatMap(id -> children.findByIdAndParent_Id(id, userId))
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "아이 프로필을 찾을 수 없어요.", 404));
    }

    private static WinterAdventureDtos.DoneStep done(WinterAdventureStep row, boolean withPayload) {
        return new WinterAdventureDtos.DoneStep(row.getWeek(), row.getStep(), row.getStoryId(), row.getCompletedAt(),
                withPayload ? row.getPayload() : null);
    }

    private void requirePayloadSize(Map<String, Object> payload) {
        int size;
        try {
            size = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8).length;
        } catch (JsonProcessingException error) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "payload를 읽을 수 없어요.");
        }
        if (size > MAX_PAYLOAD_BYTES) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "payload가 너무 커요.");
        }
    }
}
