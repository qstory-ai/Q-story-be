package com.qstory.backend.winterorder;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qstory.backend.common.error.GlobalExceptionHandler;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 195: 환불 요청은 본문 없이도, 사유를 담아서도 된다. 모르는 사유는 400. 배송지 고치기는 PUT /me/shipping. */
class WinterOrderControllerTest {

    private final WinterOrderService service = mock(WinterOrderService.class);
    private final WinterOrderDtos.Mine empty = new WinterOrderDtos.Mine(null, null, false, null);
    private MockMvc mvc;
    private UUID userId;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new WinterOrderController(service, new CurrentUserResolver()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
        CurrentUser user = new CurrentUser(UUID.randomUUID(), Role.PARENT, null);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        userId = user.userId();
        // 사유 확인은 서비스의 실제 규칙을 그대로 쓴다.
        when(service.requestRefund(any(), any())).thenAnswer(i -> {
            WinterOrderDtos.RefundRequest request = i.getArgument(1);
            WinterOrderService.refundReason(request == null ? null : request.reason());
            return empty;
        });
        when(service.requestRefund(any(), isNull())).thenReturn(empty);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void refundWithoutAnyBodyStillWorks() throws Exception {
        mvc.perform(post("/v1/winter-order/me/refund")).andExpect(status().isOk());
        verify(service).requestRefund(eq(userId), isNull());
    }

    @Test
    void refundWithReasonPassesItOn() throws Exception {
        mvc.perform(post("/v1/winter-order/me/refund").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"NOT_INTERESTED\"}"))
                .andExpect(status().isOk());
        verify(service).requestRefund(userId, new WinterOrderDtos.RefundRequest("NOT_INTERESTED"));
    }

    @Test
    void refundWithEmptyObjectOrNullReasonIsFine() throws Exception {
        for (String body : List.of("{}", "{\"reason\":null}")) {
            mvc.perform(post("/v1/winter-order/me/refund").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void refundWithUnknownReasonIs400() throws Exception {
        mvc.perform(post("/v1/winter-order/me/refund").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"TOO_EXPENSIVE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.failure.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shippingIsAPut() throws Exception {
        when(service.updateShipping(any(), any())).thenReturn(empty);
        mvc.perform(put("/v1/winter-order/me/shipping").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"김하늘\",\"phone\":\"010-1234-5678\",\"zip\":\"04524\","
                                + "\"address\":\"서울 중구 세종대로 110\",\"addressDetail\":\"3층\",\"agreed\":true}"))
                .andExpect(status().isOk());
        verify(service).updateShipping(userId, new WinterOrderDtos.ShippingRequest("김하늘", "010-1234-5678", "04524",
                "서울 중구 세종대로 110", "3층", true));
    }

    @Test
    void placeReadsNestedShipping() throws Exception {
        when(service.place(any(), any())).thenReturn(new WinterOrderDtos.PlaceResult(true, null, null));
        UUID child = UUID.randomUUID();
        mvc.perform(post("/v1/winter-order").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"termsAgreed\":true,\"product\":\"PREMIUM\",\"childId\":\"" + child + "\","
                                + "\"shipping\":{\"name\":\"김하늘\",\"phone\":\"01012345678\",\"zip\":\"04524\","
                                + "\"address\":\"서울\",\"agreed\":true}}"))
                .andExpect(status().isCreated());
        verify(service).place(userId, new WinterOrderDtos.PlaceRequest(true, null, null, null, null, "PREMIUM", child,
                new WinterOrderDtos.ShippingRequest("김하늘", "01012345678", "04524", "서울", null, true)));
    }

    @Test
    void bookConfirmAndFixArePosts() throws Exception {
        when(service.confirmBookProof(any())).thenReturn(empty);
        when(service.sendBookFix(any(), any())).thenReturn(empty);
        mvc.perform(post("/v1/winter-order/me/book/confirm")).andExpect(status().isOk());
        verify(service).confirmBookProof(userId);
        mvc.perform(post("/v1/winter-order/me/book/fix").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"3쪽 이름\"}"))
                .andExpect(status().isOk());
        verify(service).sendBookFix(userId, new WinterOrderDtos.BookFixRequest("3쪽 이름"));
    }
}
