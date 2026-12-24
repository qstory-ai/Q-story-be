package com.qstory.backend.storyadmin.service;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.story.entity.Story;
import com.qstory.backend.story.repository.StoryRepository;
import com.qstory.backend.storyadmin.dto.StoryAccessRequest;
import com.qstory.backend.storyadmin.dto.StoryAccessView;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * STAFF가 이야기별 공개일(opens_at)과 이용권 잠금(requires_entitlement)을 바꾼다.
 *
 * <p>story.yaml의 access 블록과 같은 두 값을 다룬다. 그래서 access 블록이 있는 story.yaml을
 * 다시 임포트하면 여기서 바꾼 값은 yaml 값으로 덮인다.
 */
@Service
public class StoryAccessService {

    private static final Logger log = LoggerFactory.getLogger(StoryAccessService.class);

    private final StoryRepository storyRepository;

    public StoryAccessService(StoryRepository storyRepository) {
        this.storyRepository = storyRepository;
    }

    @Transactional(readOnly = true)
    public StoryAccessView get(String storyId) {
        return StoryAccessView.of(find(storyId));
    }

    @Transactional
    public StoryAccessView update(String storyId, StoryAccessRequest request, String actor) {
        if (request == null || request.requiresEntitlement() == null) throw invalid();
        Story story = find(storyId);
        story.setRequiresEntitlement(request.requiresEntitlement());
        story.setOpensAt(parseOpensAt(request.opensAt()));
        storyRepository.save(story);
        log.info("story access changed story={} requiresEntitlement={} opensAt={} by={}",
                storyId, story.isRequiresEntitlement(), story.getOpensAt(), actor);
        return StoryAccessView.of(story);
    }

    private Story find(String storyId) {
        return storyRepository.findById(storyId)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "그 이야기를 찾지 못했어요.", 404));
    }

    static java.time.Instant parseOpensAt(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return OffsetDateTime.parse(raw.trim()).toInstant();
        } catch (DateTimeParseException e) {
            throw invalid();
        }
    }

    private static ApiException invalid() {
        return ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "공개 설정 값이 올바르지 않아요.");
    }
}
