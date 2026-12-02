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
 * 동화 작가의 도와줘. 예전에는 다른 질문만 다시 들려줘서 아이가 여전히 무슨 말을 할지 몰랐다(QA 12-02).
 * 꼬마 기자단 힌트처럼 지금 질문에 맞는 대답 후보 세 개를 AI가 만들고, 화면은 카드로 보여 준다.
 * AI가 실패하거나 늦으면 기본 후보를 fallback=true로 내려 준다. 아이 화면이 도움을 못 받아 멈추지 않게 하려는 것이다.
 */
@RestController
@RequestMapping("/v1/stories/{storyId}")
public class AuthorHelpController {
    private static final Logger log = LoggerFactory.getLogger(AuthorHelpController.class);
    static final List<String> FALLBACK = List.of("친구들이 깜짝 놀라 박수를 쳐", "갑자기 커다란 바람이 불어와", "새 친구를 만나서 같이 놀아");

    private final StoryRegistryService stories;
    private final ActivityContextService context;
    private final CurrentUserResolver users;
    private final OpenRouterClient ai;
    private final AppProperties config;

    public AuthorHelpController(StoryRegistryService stories, ActivityContextService context, CurrentUserResolver users,
            OpenRouterClient ai, AppProperties config) {
        this.stories = stories; this.context = context; this.users = users; this.ai = ai; this.config = config;
    }

    /** topic은 지금 장면과 고른 모험, question은 큐돌이가 지금 건넨 말, notes는 아이가 이미 말한 생각이다. */
    public record AuthorHintRequest(String topic, String question, List<String> notes, String ageBand) {}

    @PostMapping("/author-hints")
    public Map<String, Object> hints(@PathVariable String storyId, @RequestBody AuthorHintRequest input) {
        if (input == null
                || (input.topic() != null && input.topic().length() > 240)
                || (input.question() != null && input.question().length() > 240)
                || (input.notes() != null && (input.notes().size() > 8
                        || input.notes().stream().anyMatch(note -> note == null || note.length() > 1000))))
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "도움말을 준비할 질문을 확인해 줘.");
        var story = stories.resolveCompanionChatContext(storyId, "AUTHOR", null, users.currentOrNull()).story();
        if (!story.catalog().activities().contains("AUTHOR"))
            throw ApiException.contractError(ErrorCode.STORY_CONTEXT_NOT_ALLOWED, "이 이야기에는 없는 활동이에요.");
        List<String> notes = input.notes() == null ? List.of() : input.notes().stream().filter(note -> !note.isBlank()).toList();
        var result = new LinkedHashMap<String, Object>();
        try {
            result.put("hints", ai.generateAuthorHints(new OpenRouterClient.AuthorHintInput(story.title(), context.facts(story),
                    input.topic(), input.question(), notes, input.ageBand() == null ? "UNKNOWN" : input.ageBand()),
                    RequestDeadline.startingNow(config.requestTimeoutMs())));
            result.put("fallback", false);
        } catch (RuntimeException failure) {
            log.warn("author-hints.fallback storyId={} reason={}", story.storyId(), failure.getClass().getSimpleName());
            result.put("hints", FALLBACK);
            result.put("fallback", true);
        }
        result.put("version", OpenRouterClient.AUTHOR_HINT_VERSION);
        return result;
    }
}
