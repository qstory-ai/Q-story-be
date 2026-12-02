package com.qstory.backend.activity;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 활동 문구(db/schema/108)를 이야기 하나 기준으로 합친다. 기본 행(story_id null)을 먼저 깔고 그 이야기 행을 위에 덮는다.
 * 객체는 키 단위로 합치고 배열과 글은 통째로 바꾼다. 글 안의 {변수}는 화면이 채운다.
 *
 * <p>문구를 읽지 못해도 활동은 계속돼야 하므로 실패하면 빈 묶음을 돌려준다. 화면은 그때 코드의 기본 문구를 쓴다.
 */
@Service
public class ActivityContentService {
    private static final Logger log = LoggerFactory.getLogger(ActivityContentService.class);
    private final ActivityContentRepository rows;

    public ActivityContentService(ActivityContentRepository rows) { this.rows = rows; }

    /** {COMMON: {vars}, PICK: {...}, REPORTER: {...}, AUTHOR: {...}, ROBOT: {...}} */
    public Map<String, Object> resolve(String storyId) {
        List<ActivityContent> found;
        try {
            found = rows.findByStoryIdIsNullOrStoryId(storyId);
        } catch (RuntimeException failure) {
            log.warn("activity-content.read-failed storyId={} reason={}", storyId, failure.getClass().getSimpleName());
            return Map.of();
        }
        return merge(found);
    }

    static Map<String, Object> merge(List<ActivityContent> found) {
        var result = new LinkedHashMap<String, Object>();
        found.stream()
                .sorted(Comparator.comparing((ActivityContent row) -> row.getStoryId() != null))
                .forEach(row -> result.merge(row.getActivity(), row.getContent() == null ? Map.of() : row.getContent(),
                        (base, over) -> deepMerge(asMap(base), asMap(over))));
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    static Map<String, Object> deepMerge(Map<String, Object> base, Map<String, Object> over) {
        var result = new LinkedHashMap<String, Object>(base);
        over.forEach((key, value) -> result.merge(key, value, (left, right) ->
                left instanceof Map<?, ?> && right instanceof Map<?, ?> ? deepMerge(asMap(left), asMap(right)) : right));
        return result;
    }
}
