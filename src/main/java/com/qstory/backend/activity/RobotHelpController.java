package com.qstory.backend.activity;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.story.service.StoryRegistryService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로봇 만들기의 도와줘 큐돌이. 꼬마 기자단 힌트(activity-hints)와 같은 방식으로 지금 질문에 맞는 대답 예시 두 개를 AI가 만든다.
 * AI가 실패하거나 늦으면 주제별 기본 예시를 fallback=true로 내려 준다. 아이 화면이 도움을 못 받아 멈추지 않게 하려는 것이다.
 */
@RestController
@RequestMapping("/v1/stories/{storyId}")
public class RobotHelpController {
    private static final Logger log = LoggerFactory.getLogger(RobotHelpController.class);
    static final List<String> TOPICS = List.of("APPEARANCE", "JOB", "REASON");
    static final Map<String, List<String>> FALLBACK = Map.of(
            "APPEARANCE", List.of("동글동글한 머리에 반짝이는 눈", "바퀴 대신 기다란 다리가 있어"),
            "JOB", List.of("밤에 무서울 때 불을 켜 줘", "같이 놀아 주고 이야기를 들어 줘"),
            "REASON", List.of("혼자 있으면 심심하니까", "친구를 도와주고 싶어서"));
    /** 집 짓기(ROBOT.theme = HOUSE) 이야기의 기본 예시. 주제는 외형 · 특별한 기능 · 하고 싶은 일이다. */
    static final Map<String, List<String>> HOUSE_FALLBACK = Map.of(
            "APPEARANCE", List.of("구름 위에 떠 있는 동그란 집", "초콜릿 벽에 사탕 창문이 있어"),
            "JOB", List.of("버튼을 누르면 방이 미끄럼틀이 돼", "지붕이 열려서 밤하늘 별이 보여"),
            "REASON", List.of("친구들이랑 파자마 파티 하고 싶어", "동생이랑 숨바꼭질 하고 싶어"));

    private final StoryRegistryService stories;
    private final ActivityContextService context;
    private final CurrentUserResolver users;
    private final OpenRouterClient ai;
    private final AppProperties config;
    private ActivityContentService content;

    public RobotHelpController(StoryRegistryService stories, ActivityContextService context, CurrentUserResolver users,
            OpenRouterClient ai, AppProperties config) {
        this.stories = stories; this.context = context; this.users = users; this.ai = ai; this.config = config;
    }

    /** 집 짓기 테마를 읽는 문구 서비스. 없으면(단위 테스트) 늘 로봇이다. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setActivityContent(ActivityContentService content) { this.content = content; }

    /** topic은 APPEARANCE · JOB · REASON, question은 큐돌이가 지금 건넨 말, notes는 설계 노트에 모인 답이다. */
    public record RobotHintRequest(String topic, String question, List<String> notes, String ageBand) {}

    @PostMapping("/robot-hints")
    public Map<String, Object> hints(@PathVariable String storyId, @RequestBody RobotHintRequest input) {
        if (input == null || input.topic() == null || !TOPICS.contains(input.topic())
                || (input.question() != null && input.question().length() > 240)
                || (input.notes() != null && (input.notes().size() > 3
                        || input.notes().stream().anyMatch(note -> note == null || note.length() > 1000))))
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "도움말을 준비할 질문을 확인해 줘.");
        var story = stories.resolveCompanionChatContext(storyId, "ROBOT", null, users.currentOrNull()).story();
        if (!story.catalog().activities().contains("ROBOT"))
            throw ApiException.contractError(ErrorCode.STORY_CONTEXT_NOT_ALLOWED, "이 이야기에는 없는 활동이에요.");
        List<String> notes = input.notes() == null ? List.of() : input.notes().stream().filter(note -> !note.isBlank()).toList();
        String theme = content == null ? "ROBOT" : ActivityContentService.robotTheme(content.resolve(story.storyId()));
        boolean house = ActivityContentService.HOUSE.equals(theme);
        var result = new LinkedHashMap<String, Object>();
        try {
            result.put("hints", ai.generateRobotHints(new OpenRouterClient.RobotHintInput(story.title(), context.facts(story),
                    input.topic(), input.question(), notes, input.ageBand() == null ? "UNKNOWN" : input.ageBand(), theme),
                    RequestDeadline.startingNow(config.requestTimeoutMs())));
            result.put("fallback", false);
        } catch (RuntimeException failure) {
            log.warn("robot-hints.fallback storyId={} topic={} reason={}", story.storyId(), input.topic(), failure.getClass().getSimpleName());
            result.put("hints", (house ? HOUSE_FALLBACK : FALLBACK).get(input.topic()));
            result.put("fallback", true);
        }
        result.put("version", OpenRouterClient.ROBOT_HINT_VERSION);
        return result;
    }
}
