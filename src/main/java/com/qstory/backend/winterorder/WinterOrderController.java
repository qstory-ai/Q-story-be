package com.qstory.backend.winterorder;

import com.qstory.backend.identity.security.CurrentUserResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 겨울방학 그림책 모험대 1기 구매(189). 보호자 계정으로 로그인해서 부른다. 결제는 계좌이체만 받는다.
 * 새로 주문하면 201, 입금 대기 주문이 이미 있으면 200과 그 주문(created=false)을 돌려준다.
 */
@Tag(name = "Winter order", description = "겨울방학 그림책 모험대 1기 계좌이체 주문")
@RestController
public class WinterOrderController {

    private final WinterOrderService service;
    private final CurrentUserResolver currentUserResolver;

    public WinterOrderController(WinterOrderService service, CurrentUserResolver currentUserResolver) {
        this.service = service;
        this.currentUserResolver = currentUserResolver;
    }

    @Operation(summary = "Price and period before ordering",
            description = "Parent accounts only. {open, opensAt, closesAt, product, listPrice, discount, amount, preregApplied, "
                    + "accountEmail, cohort, accessStartsOn, accessEndsOn, depositHours, products[{product, listPrice, discount, amount}]}. "
                    + "Top-level prices are BASIC. QA test accounts are always open.")
    @GetMapping("/v1/winter-order/quote")
    public WinterOrderDtos.Quote quote() {
        return service.quote(currentUserResolver.require().userId());
    }

    @Operation(summary = "My latest order",
            description = "{order, bank, passOpen}. order is null before ordering. bank is shown while waiting for the "
                    + "deposit (PENDING, CHECKING, EXPIRED). bank.ready=false when the server has no account configured.")
    @GetMapping("/v1/winter-order/me")
    public WinterOrderDtos.Mine mine() {
        return service.mine(currentUserResolver.require().userId());
    }

    @Operation(summary = "Place a bank transfer order",
            description = "Body {termsAgreed:true, product?: BASIC|PREMIUM, childId?, shipping?: {name, phone, zip, address, "
                    + "addressDetail?, agreed:true}, entryFrom?, utmSource?, utmMedium?, utmCampaign?}. PREMIUM needs childId and "
                    + "shipping (400 VALIDATION_FAILED otherwise); BASIC ignores both. 201 {created:true, order, bank} or 200 {created:false, ...} when an order "
                    + "is already waiting for the deposit. 409 WINTER_ORDER_CLOSED outside the window, 409 WINTER_ORDER_EXISTS "
                    + "when the pass is already open.")
    @PostMapping("/v1/winter-order")
    public ResponseEntity<WinterOrderDtos.PlaceResult> place(
            @RequestBody(required = false) WinterOrderDtos.PlaceRequest request) {
        WinterOrderDtos.PlaceResult result = service.place(currentUserResolver.require().userId(), request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result);
    }

    @Operation(summary = "Cancel my order before paying", description = "PENDING or CHECKING only. 409 WINTER_ORDER_STATE otherwise.")
    @PostMapping("/v1/winter-order/me/cancel")
    public WinterOrderDtos.Mine cancel() {
        return service.cancel(currentUserResolver.require().userId());
    }

    @Operation(summary = "Send deposit details",
            description = "Body {depositorName, depositedAt?, amount?}. Moves PENDING, CHECKING or EXPIRED to CHECKING so an "
                    + "admin can match the transfer.")
    @PostMapping("/v1/winter-order/me/deposit-check")
    public WinterOrderDtos.Mine requestCheck(@RequestBody(required = false) WinterOrderDtos.CheckRequest request) {
        return service.requestCheck(currentUserResolver.require().userId(), request);
    }

    @Operation(summary = "Ask for a refund",
            description = "PAID only. Optional body {reason?: SCHEDULE|NOT_INTERESTED|HARD_TO_USE|OTHER}; no body is fine. "
                    + "400 VALIDATION_FAILED for an unknown reason. The pass stays open until an admin refunds.")
    @PostMapping("/v1/winter-order/me/refund")
    public WinterOrderDtos.Mine requestRefund(@RequestBody(required = false) WinterOrderDtos.RefundRequest request) {
        return service.requestRefund(currentUserResolver.require().userId(), request);
    }

    @Operation(summary = "Add or change premium shipping",
            description = "Body {name, phone, zip, address, addressDetail?, agreed:true}. Latest order must be PREMIUM and "
                    + "PENDING, CHECKING or PAID, else 409 WINTER_ORDER_STATE. 400 VALIDATION_FAILED for a bad field. "
                    + "Returns the same shape as GET /v1/winter-order/me.")
    @PutMapping("/v1/winter-order/me/shipping")
    public WinterOrderDtos.Mine updateShipping(@RequestBody(required = false) WinterOrderDtos.ShippingRequest request) {
        return service.updateShipping(currentUserResolver.require().userId(), request);
    }

    @Operation(summary = "Confirm the premium book proof",
            description = "MY-25. PAID premium order in the PROOF stage with proof pages only. Moves the book to PRINTING. "
                    + "Calling again after confirming returns the same order. 409 WINTER_ORDER_STATE otherwise.")
    @PostMapping("/v1/winter-order/me/book/confirm")
    public WinterOrderDtos.Mine confirmBookProof() {
        return service.confirmBookProof(currentUserResolver.require().userId());
    }

    @Operation(summary = "Send fixes for the premium book proof",
            description = "MY-25. Body {note} (1-1000 chars). PROOF stage only; moves the book back to EDITING. "
                    + "400 VALIDATION_FAILED for an empty or long note, 409 WINTER_ORDER_STATE otherwise.")
    @PostMapping("/v1/winter-order/me/book/fix")
    public WinterOrderDtos.Mine sendBookFix(@RequestBody(required = false) WinterOrderDtos.BookFixRequest request) {
        return service.sendBookFix(currentUserResolver.require().userId(), request);
    }
}
