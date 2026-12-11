package com.qstory.backend.activity;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Amazon SNS가 SES 이벤트를 보내는 주소. 로그인 없이 열려 있고, 믿을 근거는 SNS 서명과 주제 ARN이다(SesEventService).
 * SNS는 Content-Type을 text/plain으로 보내므로 본문을 문자열로 받는다. 2xx가 아니면 SNS가 다시 보낸다.
 */
@RestController
public class SesEventController {
    private final SesEventService events;

    public SesEventController(SesEventService events) {
        this.events = events;
    }

    @PostMapping("/v1/webhooks/ses-events")
    public ResponseEntity<Void> receive(@RequestBody(required = false) String body) {
        return switch (events.handle(body == null ? "" : body)) {
            case DISABLED -> ResponseEntity.notFound().build();
            case REJECTED -> ResponseEntity.status(403).build();
            default -> ResponseEntity.noContent().build();
        };
    }
}
