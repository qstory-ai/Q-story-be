package com.qstory.backend.activity;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.util.RequestDeadline;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.playsession.service.PlaySessionService;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient.AuthorMoment;
import com.qstory.backend.provider.openrouter.util.OpenRouterClient.AuthorPlan;
import com.qstory.backend.story.service.StoryRegistryService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

/**
 * 동화작가 시작 계획. 아이가 어디서 이야기를 이어 갈지 고르지 않아도 되게, 읽는 동안 남은 대화(play_turn)에서
 * 아이가 가장 관심을 보인 장면을 AI가 고르고 첫 말과 첫 질문을 만든다.
 *
 * <p>어느 회차를 읽을지
 * <ul>
 *   <li>로그인했으면 화면이 넘긴 읽기 회차(readingSessionId)가 이 계정 것일 때 그 회차, 아니면 이 계정이 이 이야기를 가장 최근에 읽은 회차.</li>
 *   <li>로그인하지 않았으면 데모 회차 중 betaSessionId가 맞는 것만. 회차 id만 알아서는 남의 대화를 못 읽는다.</li>
 * </ul>
 * 기록이 없거나 AI가 실패하면 "이야기의 마지막 뒤"에서 시작하는 기본 계획을 준다.
 *
 * <p>책이 장면 1을 정해 두었으면(AUTHOR.sceneOneId) AI는 장면을 고르지 않고 그 장면으로 첫 말과 질문만 만든다.
 * HG는 기획서대로 2장(빵 조각) 장면을 바꾸는 활동이라 AI가 고른 회차에 붙으면 안 된다.
 */
@RestController
@RequestMapping("/v1/stories/{storyId}")
public class AuthorPlanController {
    private static final Logger log = LoggerFactory.getLogger(AuthorPlanController.class);
    static final int MAX_MOMENTS = 24;
    static final int MAX_MOMENT_CHARS = 160;

    private final StoryRegistryService stories;
    private final ActivityContextService context;
    private final CurrentUserResolver users;
    private final OpenRouterClient ai;
    private final PlaySessionService playSessions;
    private final AppProperties config;
    private final ActivityContentService content;

    @Autowired
    public AuthorPlanController(StoryRegistryService stories, ActivityContextService context, CurrentUserResolver users,
            OpenRouterClient ai, PlaySessionService playSessions, AppProperties config, ActivityContentService content) {
        this.stories = stories; this.context = context; this.users = users;
        this.ai = ai; this.playSessions = playSessions; this.config = config; this.content = content;
    }

    /** 활동 문구 없이 만드는 테스트용 생성자. */
    public AuthorPlanController(StoryRegistryService stories, ActivityContextService context, CurrentUserResolver users,
            OpenRouterClient ai, PlaySessionService playSessions, AppProperties config) {
        this(stories, context, users, ai, playSessions, config, null);
    }

    public record PlanRequest(UUID readingSessionId, UUID betaSessionId, UUID childId, UUID tutorStudentId) {}

    @PostMapping("/author-plan")
    public Map<String, Object> plan(@PathVariable String storyId, @RequestBody(required = false) PlanRequest body) {
        PlanRequest input = body == null ? new PlanRequest(null, null, null, null) : body;
        CurrentUser caller = users.currentOrNull();
        var story = stories.resolveCompanionChatContext(storyId, "AUTHOR", null, caller).story();
        if (!story.catalog().activities().contains("AUTHOR"))
            throw ApiException.contractError(ErrorCode.STORY_CONTEXT_NOT_ALLOWED, "이 이야기에는 없는 활동이에요.");
        List<Map<String, String>> scenes = context.scenes(storyId);
        List<AuthorMoment> moments = moments(readingTurns(story.storyId(), input, caller));
        Map<String, Object> copy = content == null ? Map.of() : content.resolve(story.storyId());
        String fixed = fixedScene(copy, scenes);
        List<Map<String, String>> choices = fixed == null ? scenes
                : scenes.stream().filter(scene -> fixed.equals(scene.get("id"))).toList();

        AuthorPlan plan = null;
        if (!moments.isEmpty()) {
            try {
                plan = ai.generateAuthorPlan(story.title(), context.facts(story), choices, moments,
                        fixed == null ? null : copyText(copy, "sceneOneGuide"),
                        RequestDeadline.startingNow(config.requestTimeoutMs()));
            } catch (RuntimeException error) {
                log.warn("author-plan.failed storyId={} reason={}", story.storyId(), error.getClass().getSimpleName());
            }
        }
        boolean fromReading = plan != null;
        if (plan == null) plan = fixed == null ? fallback(story.title()) : fixedFallback(story.title(), fixed, copy);
        String sceneId = fixed != null ? fixed : knownScene(plan.sceneId(), scenes);

        var result = new LinkedHashMap<String, Object>();
        result.put("sceneId", sceneId);
        result.put("sceneTitle", ActivityContextService.ENDING.equals(sceneId) ? "이야기의 마지막 뒤" : titleOf(sceneId, scenes));
        result.put("imageUrl", context.sceneImageUrl(storyId, sceneId));
        result.put("recap", plan.recap());
        result.put("question", plan.question());
        result.put("fromReading", fromReading);
        result.put("version", OpenRouterClient.AUTHOR_PLAN_VERSION);
        return result;
    }

    public record RecapRequest(String sceneOne, String theme, String sceneTwo) {}

    /**
     * 동화 작가 재료 모으기(2차 수정안 25-1). 두 장면에서 아이가 한 말과 고른 모험을 재료 카드 값으로 줄인다.
     * AI가 실패하면 오류 대신 summarized=false로 빈 값을 준다. 화면은 그때 아이 말을 그대로 줄여 쓴다.
     */
    @PostMapping("/author-recap")
    public Map<String, Object> recap(@PathVariable String storyId, @RequestBody RecapRequest input) {
        if (input == null || blankOrLong(input.sceneOne(), 1000) || blankOrLong(input.sceneTwo(), 1000)
                || (input.theme() != null && input.theme().length() > 120))
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "정리할 이야기를 확인해 줘.");
        var story = stories.resolveCompanionChatContext(storyId, "AUTHOR", null, users.currentOrNull()).story();
        if (!story.catalog().activities().contains("AUTHOR"))
            throw ApiException.contractError(ErrorCode.STORY_CONTEXT_NOT_ALLOWED, "이 이야기에는 없는 활동이에요.");
        var result = new LinkedHashMap<String, Object>();
        try {
            var recap = ai.generateAuthorRecap(story.title(), input.sceneOne().strip(), input.theme(), input.sceneTwo().strip(),
                    RequestDeadline.startingNow(config.requestTimeoutMs()));
            result.put("sceneOne", recap.sceneOne()); result.put("sceneTwo", recap.sceneTwo()); result.put("line", recap.line());
            result.put("summarized", true);
        } catch (RuntimeException error) {
            log.warn("author-recap.failed storyId={} reason={}", story.storyId(), error.getClass().getSimpleName());
            result.put("sceneOne", ""); result.put("sceneTwo", ""); result.put("line", "");
            result.put("summarized", false);
        }
        result.put("version", OpenRouterClient.AUTHOR_RECAP_VERSION);
        return result;
    }

    private static boolean blankOrLong(String value, int max) {
        return value == null || value.isBlank() || value.length() > max;
    }

    private List<Map<String, Object>> readingTurns(String storyId, PlanRequest input, CurrentUser caller) {
        try {
            if (caller != null) {
                UUID owner = caller.userId();
                Optional<UUID> session = input.readingSessionId() != null && playSessions.isOwnedBy(input.readingSessionId(), owner)
                        ? Optional.of(input.readingSessionId())
                        : playSessions.latestSessionWithChildTurns(owner, storyId, input.childId(), input.tutorStudentId());
                return session.map(id -> playSessions.listTurns(id, owner)).orElse(List.of());
            }
            if (input.readingSessionId() == null || input.betaSessionId() == null) return List.of();
            return playSessions.anonymousStoryId(input.readingSessionId(), input.betaSessionId()).filter(storyId::equals)
                    .map(ignored -> playSessions.listAnonymousTurns(input.readingSessionId())).orElse(List.of());
        } catch (RuntimeException error) {
            // 기록을 못 읽어도 활동은 기본 계획으로 시작한다.
            log.warn("author-plan.turns-unavailable storyId={} reason={}", storyId, error.getClass().getSimpleName());
            return List.of();
        }
    }

    /**
     * 읽기 대화에서 아이가 한 말과 고른 행동만 추린다. 도와줘 버튼으로 들어온 줄은 버튼 글이라 뺀다.
     * 최근 것 위주로 MAX_MOMENTS줄까지.
     */
    static List<AuthorMoment> moments(List<Map<String, Object>> turns) {
        List<AuthorMoment> result = new ArrayList<>();
        for (Map<String, Object> turn : turns) {
            String sceneId = String.valueOf(turn.getOrDefault("sceneId", ""));
            String text = turn.get("text") instanceof String value ? value.trim() : "";
            if ("ACTION_CONFIRMED".equals(turn.get("event"))) {
                String label = turn.get("suggestionLabel") instanceof String value && !value.isBlank() ? value.trim() : text;
                if (!label.isBlank()) result.add(new AuthorMoment(sceneId, "고른 행동: " + clip(label)));
                continue;
            }
            if (!"CHILD".equals(turn.get("role")) || "HELP".equals(turn.get("entryMode")) || text.length() < 2) continue;
            result.add(new AuthorMoment(sceneId, "아이 말: " + clip(text)));
        }
        return result.size() <= MAX_MOMENTS ? result : result.subList(result.size() - MAX_MOMENTS, result.size());
    }

    static AuthorPlan fallback(String bookTitle) {
        return new AuthorPlan(ActivityContextService.ENDING,
                "「" + bookTitle + "」의 마지막 장면 기억나? 거기서 우리만의 새 이야기를 이어 보자!",
                "이야기가 끝난 다음 날, 어떤 일이 생겼을까?");
    }

    /** 책이 정해 둔 장면 1(AUTHOR.sceneOneId). 값이 없거나 장면 목록에 없으면 null이라 AI가 고른다. */
    static String fixedScene(Map<String, Object> copy, List<Map<String, String>> scenes) {
        String id = copyText(copy, "sceneOneId");
        return id != null && scenes.stream().anyMatch(scene -> id.equals(scene.get("id"))) ? id : null;
    }

    /** 장면이 정해진 책의 기본 계획. 책 문구(sceneOneRecap, sceneOneQuestion)가 없으면 일반 기본 계획의 말을 쓴다. */
    static AuthorPlan fixedFallback(String bookTitle, String sceneId, Map<String, Object> copy) {
        AuthorPlan base = fallback(bookTitle);
        String recap = copyText(copy, "sceneOneRecap");
        String question = copyText(copy, "sceneOneQuestion");
        return new AuthorPlan(sceneId, recap == null ? base.recap() : recap, question == null ? base.question() : question);
    }

    /** 합친 활동 문구(ActivityContentService.resolve)에서 AUTHOR 글 하나. 없거나 비었으면 null. */
    static String copyText(Map<String, Object> resolved, String key) {
        if (resolved == null || !(resolved.get("AUTHOR") instanceof Map<?, ?> author)) return null;
        return author.get(key) instanceof String value && !value.isBlank() ? value.strip() : null;
    }

    /** 목록에 없는 장면 id는 ENDING으로 바꾼다. */
    static String knownScene(String sceneId, List<Map<String, String>> scenes) {
        if (sceneId == null || sceneId.isBlank()) return ActivityContextService.ENDING;
        return scenes.stream().anyMatch(scene -> sceneId.equals(scene.get("id"))) ? sceneId : ActivityContextService.ENDING;
    }

    private static String titleOf(String sceneId, List<Map<String, String>> scenes) {
        return scenes.stream().filter(scene -> sceneId.equals(scene.get("id"))).map(scene -> scene.get("title"))
                .findFirst().orElse("이야기의 마지막 뒤");
    }

    private static String clip(String value) {
        return value.length() <= MAX_MOMENT_CHARS ? value : value.substring(0, MAX_MOMENT_CHARS);
    }
}
