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

    /**
     * 로봇 활동의 테마. 헨젤과 그레텔은 같은 활동(ROBOT) 흐름으로 로봇 대신 집을 짓는다(db/schema/152, ROBOT.theme = HOUSE).
     * AI 프롬프트는 이 값으로 로봇 설계와 집 설계를 가른다. 문구를 못 읽거나 모르는 값이면 ROBOT이다.
     */
    public static final String HOUSE = "HOUSE";

    public String robotTheme(String storyId) {
        return robotTheme(resolve(storyId));
    }

    /** 합친 문구(resolve 결과)에서 테마를 읽는다. 부르는 쪽이 서비스를 목으로 바꿔도 빈 맵이면 ROBOT이 나온다. */
    public static String robotTheme(Map<String, Object> resolved) {
        return resolved != null && HOUSE.equals(asMap(resolved.get("ROBOT")).get("theme")) ? HOUSE : "ROBOT";
    }

    /** AI에게 넘길 활동 이름. 집 짓기 이야기의 ROBOT 활동은 HOUSE로 바꿔 프롬프트가 집 설계 규칙을 따르게 한다. */
    public String promptActivity(String storyId, String activity) {
        return "ROBOT".equals(activity) ? promptActivity(resolve(storyId), activity) : activity;
    }

    public static String promptActivity(Map<String, Object> resolved, String activity) {
        return "ROBOT".equals(activity) && HOUSE.equals(robotTheme(resolved)) ? HOUSE : activity;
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
