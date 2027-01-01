package com.qstory.backend.mailoptout;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Mail opt-out", description = "메일 수신 거부 링크")
@RestController
public class MailOptOutController {

    private final MailOptOutService service;

    public MailOptOutController(MailOptOutService service) {
        this.service = service;
    }

    @Operation(summary = "Unsubscribe from a mail link",
            description = "No auth. Body {token} from the t= query of the link at the bottom of an advertising mail. "
                    + "{kind: winter-prereg|marketing, done}. winter-prereg turns off the pre-registration purchase mail only "
                    + "(the application and discount stay). marketing turns off the account's marketing opt-in. "
                    + "Idempotent. 400 VALIDATION_FAILED when the token is wrong or expired.")
    @PostMapping("/v1/mail/unsubscribe")
    public MailOptOutService.Result unsubscribe(@RequestBody(required = false) MailOptOutService.Request request) {
        return service.unsubscribe(request);
    }
}
