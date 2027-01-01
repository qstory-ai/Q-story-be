package com.qstory.backend.winterprereg;

import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 겨울방학 그림책 모험대 1기 사전신청(187). 상태 조회와 비회원 신청은 로그인 없이, 나머지는 로그인한 계정으로 부른다.
 * 새로 신청하면 201, 이미 신청했으면 200과 그 신청(created=false)을 돌려준다.
 */
@Tag(name = "Winter pre-registration", description = "겨울방학 그림책 모험대 1기 사전신청")
@RestController
public class WinterPreregController {

    private final WinterPreregService service;
    private final CurrentUserResolver currentUserResolver;

    public WinterPreregController(WinterPreregService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "Pre-registration window",
            description = "No auth. {eventCode, open, opensAt, closesAt, guestVerificationAvailable}. "
                    + "guestVerificationAvailable is false when the server cannot send email codes.")
    @GetMapping("/v1/winter-prereg/status")
    public WinterPreregDtos.Status status() {
        return service.status();
    }

    @Operation(summary = "My pre-registration",
            description = "Matches by account id or account email. A guest application made with the same email is linked "
                    + "to this account. Non-parent accounts always get applied=false. {applied, application}.")
    @GetMapping("/v1/winter-prereg/me")
    public WinterPreregDtos.Mine mine() {
        return service.mine(currentUserResolver.require().userId());
    }

    @Operation(summary = "Apply as a logged-in member",
            description = "Parent accounts only (403 FORBIDDEN otherwise). Uses the account email. Body {product?, privacyAgreed, purchaseMailOptIn, entryFrom?, utmSource?}. "
                    + "201 {created:true, application} or 200 {created:false, application} when already applied. "
                    + "409 WINTER_PREREG_CLOSED outside the window, 400 VALIDATION_FAILED without privacy consent.")
    @PostMapping("/v1/winter-prereg")
    public ResponseEntity<WinterPreregDtos.SubmitResult> apply(
            @RequestBody(required = false) WinterPreregDtos.MemberRequest request) {
        WinterPreregDtos.SubmitResult result = service.applyMember(currentUserResolver.require().userId(), request);
        return respond(result);
    }

    @Operation(summary = "Apply as a guest",
            description = "No auth. Body {email, verificationToken, product?, privacyAgreed, purchaseMailOptIn, entryFrom?, "
                    + "utmSource?}. Needs an unused token from POST /v1/auth/email-verification/confirm for the same email. "
                    + "An email that already has an account is accepted too (a member not logged in on this browser); "
                    + "the application is linked to that account on the next GET /me after login.")
    @PostMapping("/v1/winter-prereg/guest")
    public ResponseEntity<WinterPreregDtos.SubmitResult> applyGuest(
            @RequestBody(required = false) WinterPreregDtos.GuestRequest request) {
        return respond(service.applyGuest(request));
    }

    @Operation(summary = "Look up a guest pre-registration",
            description = "No auth. Body {email, verificationToken}. Uses up the token from POST /v1/auth/email-verification/confirm "
                    + "(send with purpose=winter-prereg). Works after the window closes. {applied, application, guestKey, "
                    + "guestKeyExpiresAt}. guestKey is a 30-minute key for this application only (null when nothing was found). "
                    + "400 when the token is missing, used or for another email.")
    @PostMapping("/v1/winter-prereg/guest/lookup")
    public WinterPreregDtos.GuestLookup lookupGuest(
            @RequestBody(required = false) WinterPreregDtos.GuestLookupRequest request) {
        return service.lookupGuest(request);
    }

    @Operation(summary = "Change the purchase mail opt-in as a guest",
            description = "No auth. Body {guestKey, purchaseMailOptIn}. guestKey comes from POST /guest/lookup. Does not change "
                    + "the application or discount eligibility. 200 {applied:true, application}. 400 when the key is wrong or "
                    + "expired, 404 when the application was canceled.")
    @PostMapping("/v1/winter-prereg/guest/mail")
    public WinterPreregDtos.Mine guestMail(@RequestBody(required = false) WinterPreregDtos.GuestMailRequest request) {
        return service.guestUpdateMail(request);
    }

    @Operation(summary = "Cancel a guest pre-registration",
            description = "No auth. Body {guestKey} from POST /guest/lookup. The pre-registration discount goes away. "
                    + "204 even when it was already canceled. 400 when the key is wrong or expired.")
    @PostMapping("/v1/winter-prereg/guest/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void guestCancel(@RequestBody(required = false) WinterPreregDtos.GuestKeyRequest request) {
        service.guestCancel(request);
    }

    @Operation(summary = "Change the purchase mail opt-in",
            description = "Parent accounts only (403 FORBIDDEN otherwise). Body {purchaseMailOptIn}. Works after the window "
                    + "closes. Does not change discount eligibility. 200 {applied:true, application}, 404 NOT_FOUND "
                    + "without an application, 400 VALIDATION_FAILED without the value.")
    @PatchMapping("/v1/winter-prereg/me")
    public WinterPreregDtos.Mine updatePurchaseMail(@RequestBody(required = false) WinterPreregDtos.MailRequest request) {
        return service.updatePurchaseMail(currentUserResolver.require().userId(), request);
    }

    @Operation(summary = "Cancel my pre-registration", description = "204 even when there is nothing to cancel.")
    @DeleteMapping("/v1/winter-prereg/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel() {
        service.cancel(currentUserResolver.require().userId());
    }

    private static ResponseEntity<WinterPreregDtos.SubmitResult> respond(WinterPreregDtos.SubmitResult result) {
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result);
    }
}
