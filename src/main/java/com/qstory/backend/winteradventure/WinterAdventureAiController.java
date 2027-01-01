package com.qstory.backend.winteradventure;

import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 그림책 모험대 수·금 AI 대화와 금요일 작품. 보호자 계정으로 로그인해서 부른다. */
@Tag(name = "Winter adventure AI", description = "그림책 모험대 수요일 동글이 대화, 금요일 큐돌이 설계와 작품")
@RestController
public class WinterAdventureAiController {

    private final WinterAdventureAiService service;
    private final CurrentUserResolver currentUserResolver;

    public WinterAdventureAiController(WinterAdventureAiService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "One turn of the Wednesday/Friday conversation",
            description = "Body {scene: SUMMER|ALBUM|HELP|RECALL|DESIGN, text, history[{from: child|friend|guide, text}], "
                    + "memory{summer, question, design[]}, photo?, slot?}. Returns {speaker: FRIEND|GUIDE, speakerId, text, "
                    + "understood, note, idea, photo, needsHelp, nextQuestion, alsoNotes}. Wednesday scenes open on the TALK day, "
                    + "Friday scenes on the CREATE day (403 STORY_NOT_YET_OPEN before). 402 without an open pass, 404 for someone "
                    + "else's child, 409 STORY_NOT_AVAILABLE for a week without prompts.")
    @PostMapping("/v1/winter-adventure/children/{childId}/weeks/{week}/chat")
    public WinterAdventureAiDtos.ChatReply chat(@PathVariable UUID childId, @PathVariable int week,
            @RequestBody(required = false) WinterAdventureAiDtos.ChatRequest request) {
        return service.chat(currentUserResolver.require().userId(), childId, week, request);
    }

    @Operation(summary = "Friday work text and picture",
            description = "Body {design[1-3], summer?, question?, draw}. draw=false returns {title, summary} only. draw=true also "
                    + "returns story, reaction, aftertale and imageJobId (poll /v1/realtime-images/{id}). Up to 5 pictures per "
                    + "child and week (failed ones do not count); after that draw=true is 429 ADVENTURE_IMAGE_LIMIT and no new "
                    + "text is written, so the work already sent stays as it was.")
    @PostMapping("/v1/winter-adventure/children/{childId}/weeks/{week}/work")
    public WinterAdventureAiDtos.WorkReply work(@PathVariable UUID childId, @PathVariable int week,
            @RequestBody(required = false) WinterAdventureAiDtos.WorkRequest request) {
        return service.work(currentUserResolver.require().userId(), childId, week, request);
    }
}
