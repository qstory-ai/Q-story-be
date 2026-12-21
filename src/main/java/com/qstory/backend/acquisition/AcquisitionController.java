package com.qstory.backend.acquisition;

import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Acquisition", description = "가입한 계정의 유입 경로(utm)")
@RestController
public class AcquisitionController {

    private final AcquisitionService service;
    private final CurrentUserResolver currentUserResolver;

    public AcquisitionController(AcquisitionService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "Record my first acquisition source",
            description = "가입 직후 앱이 한 번 보낸다. {betaSessionId?, utmSource?, utmMedium?, utmCampaign?, utmContent?, firstSeenAt?}. "
                    + "이미 남긴 계정이면 아무것도 바꾸지 않는다. utm이 비면 betaSessionId 통계 세션의 utm을 쓴다.")
    @PostMapping("/v1/me/acquisition")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void record(@RequestBody(required = false) AcquisitionService.Input input) {
        service.record(currentUserResolver.require().userId(), input);
    }
}
