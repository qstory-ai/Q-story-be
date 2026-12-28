package com.qstory.backend.winteradventure;

import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 그림책 모험대 아이별 모험 기록(196). 보호자 계정으로 로그인해서 부른다. */
@Tag(name = "Winter adventure", description = "그림책 모험대 월·수·금 모험 기록")
@RestController
public class WinterAdventureController {

    private final WinterAdventureProgressService service;
    private final CurrentUserResolver currentUserResolver;

    public WinterAdventureController(WinterAdventureProgressService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "Finished adventures of my children",
            description = "{passOpen, children[{childId, name, done[{week, step: READ|TALK|CREATE, storyId, completedAt}]}]}. "
                    + "children is empty when the pass is not open. payload is omitted here.")
    @GetMapping("/v1/winter-adventure/progress")
    public WinterAdventureDtos.Progress progress() {
        return service.progress(currentUserResolver.require().userId());
    }

    @Operation(summary = "One child's adventures with what the child said",
            description = "{childId, name, done[{week, step, storyId, completedAt, payload}]}. Works after the pass ends. "
                    + "404 NOT_FOUND for someone else's child.")
    @GetMapping("/v1/winter-adventure/children/{childId}")
    public WinterAdventureDtos.ChildProgress child(@PathVariable UUID childId) {
        return service.child(currentUserResolver.require().userId(), childId);
    }

    @Operation(summary = "Mark an adventure finished",
            description = "Body {week: 1-4, step: READ|TALK|CREATE, payload?: object up to 32KB}. Repeating keeps the first "
                    + "completedAt and replaces payload. 402 ENTITLEMENT_REQUIRED without an open pass, 403 STORY_NOT_YET_OPEN "
                    + "before that day, 404 NOT_FOUND for someone else's child.")
    @PostMapping("/v1/winter-adventure/children/{childId}/steps")
    public WinterAdventureDtos.DoneStep complete(@PathVariable UUID childId,
            @RequestBody(required = false) WinterAdventureDtos.CompleteRequest request) {
        return service.complete(currentUserResolver.require().userId(), childId, request);
    }
}
