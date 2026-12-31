package com.qstory.backend.winteradventure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.winterorder.WinterAdventure;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 하다 만 모험(204). 새로고침 · 다시 로그인 · 다른 기기에서 그 자리부터 잇게 한다.
 *
 * <ul>
 *   <li>아이·주차·요일마다 한 줄이고, 저장하면 덮어쓴다.</li>
 *   <li>그 모험을 끝까지 마친 기록(winter_adventure_step)이 이 줄보다 나중이면 다 끝난 모험이라 지우고 없다고 답한다.</li>
 *   <li>남의 아이 id는 아이가 없을 때와 똑같이 404다. 이용권은 보지 않는다. 마치기에서 이미 막는다.</li>
 * </ul>
 */
@Service
public class WinterAdventureDraftService {

    /** 하다 만 기록에는 대답 몇 개와 대화 몇 줄이 들어간다. 마친 기록과 같은 상한을 쓴다. */
    static final int MAX_PAYLOAD_BYTES = WinterAdventureProgressService.MAX_PAYLOAD_BYTES;

    private final WinterAdventureDraftRepository drafts;
    private final WinterAdventureStepRepository steps;
    private final ChildRepository children;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public WinterAdventureDraftService(WinterAdventureDraftRepository drafts, WinterAdventureStepRepository steps,
            ChildRepository children, ObjectMapper objectMapper) {
        this(drafts, steps, children, objectMapper, Clock.systemUTC());
    }

    WinterAdventureDraftService(WinterAdventureDraftRepository drafts, WinterAdventureStepRepository steps,
            ChildRepository children, ObjectMapper objectMapper, Clock clock) {
        this.drafts = drafts;
        this.steps = steps;
        this.children = children;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** 하다 만 기록. 없거나 이미 마친 뒤의 옛 기록이면 payload가 null이다. */
    @Transactional
    public WinterAdventureDtos.Draft get(UUID userId, UUID childId, int week, String rawStep) {
        requireOwn(userId, childId);
        WinterAdventure.Step step = parse(week, rawStep);
        Optional<WinterAdventureDraft> found = drafts.findByChild_IdAndWeekAndStep(childId, week, step);
        if (found.isEmpty()) return empty(week, step);
        WinterAdventureDraft draft = found.get();
        boolean finishedLater = steps.findByChild_IdAndWeekAndStep(childId, week, step)
                .map(done -> !done.getUpdatedAt().isBefore(draft.getUpdatedAt()))
                .orElse(false);
        if (finishedLater) {
            drafts.delete(draft);
            return empty(week, step);
        }
        return new WinterAdventureDtos.Draft(week, step, draft.getPayload(), draft.getUpdatedAt());
    }

    @Transactional
    public WinterAdventureDtos.Draft save(UUID userId, UUID childId, int week, String rawStep,
            WinterAdventureDtos.DraftRequest request) {
        Child child = requireOwn(userId, childId);
        WinterAdventure.Step step = parse(week, rawStep);
        if (request == null || request.payload() == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "payload가 필요해요.");
        }
        requirePayloadSize(request.payload());
        Instant now = clock.instant();
        WinterAdventureDraft draft = drafts.findByChild_IdAndWeekAndStep(childId, week, step)
                .orElseGet(() -> WinterAdventureDraft.builder().child(child).week(week).step(step).build());
        draft.setPayload(request.payload());
        draft.setUpdatedAt(now);
        WinterAdventureDraft saved = drafts.save(draft);
        return new WinterAdventureDtos.Draft(week, step, saved.getPayload(), saved.getUpdatedAt());
    }

    /** 처음부터 다시 하기를 골랐을 때 지운다. 없어도 그냥 끝난다. */
    @Transactional
    public void discard(UUID userId, UUID childId, int week, String rawStep) {
        requireOwn(userId, childId);
        WinterAdventure.Step step = parse(week, rawStep);
        drafts.findByChild_IdAndWeekAndStep(childId, week, step).ifPresent(drafts::delete);
    }

    private static WinterAdventureDtos.Draft empty(int week, WinterAdventure.Step step) {
        return new WinterAdventureDtos.Draft(week, step, null, null);
    }

    private static WinterAdventure.Step parse(int week, String rawStep) {
        if (week < 1 || week > WinterAdventure.WEEKS) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "week는 1에서 4 사이여야 해요.");
        }
        if (rawStep == null) throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "step이 필요해요.");
        return WinterAdventureProgressService.parseStep(rawStep.toUpperCase(java.util.Locale.ROOT));
    }

    private Child requireOwn(UUID userId, UUID childId) {
        return Optional.ofNullable(childId)
                .flatMap(id -> children.findByIdAndParent_Id(id, userId))
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "아이 프로필을 찾을 수 없어요.", 404));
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
