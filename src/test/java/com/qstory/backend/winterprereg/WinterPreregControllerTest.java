package com.qstory.backend.winterprereg;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.error.GlobalExceptionHandler;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import java.time.OffsetDateTime;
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

/** 187: FE와 맞춘 응답 모양. 새로 만들면 201, 이미 있으면 200, 로그인이 필요한 곳은 401, 마감은 409. */
class WinterPreregControllerTest {

    private final WinterPreregService service = mock(WinterPreregService.class);
    private MockMvc mvc;
    private static final UUID APP_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new WinterPreregController(service, new CurrentUserResolver()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static WinterPreregDtos.Application app(boolean member) {
        return new WinterPreregDtos.Application(APP_ID, "winter-2027-1", "parent@example.com", "BASIC", true,
                OffsetDateTime.parse("2026-12-28T09:30:00+09:00"), member);
    }

    private static UUID login() {
        CurrentUser user = new CurrentUser(UUID.randomUUID(), Role.PARENT, null);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        return user.userId();
    }

    @Test
    void statusIsPublic() throws Exception {
        when(service.status()).thenReturn(new WinterPreregDtos.Status("winter-2027-1", true,
                OffsetDateTime.parse("2026-12-28T00:00:00+09:00"), OffsetDateTime.parse("2027-01-04T00:00:00+09:00"), true));
        mvc.perform(get("/v1/winter-prereg/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventCode").value("winter-2027-1"))
                .andExpect(jsonPath("$.open").value(true))
                .andExpect(jsonPath("$.opensAt").value("2026-12-28T00:00:00+09:00"))
                .andExpect(jsonPath("$.closesAt").value("2027-01-04T00:00:00+09:00"))
                .andExpect(jsonPath("$.guestVerificationAvailable").value(true));
    }

    @Test
    void memberEndpointsNeedLogin() throws Exception {
        mvc.perform(get("/v1/winter-prereg/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/v1/winter-prereg").contentType(MediaType.APPLICATION_JSON).content("{\"privacyAgreed\":true}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/v1/winter-prereg/me")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/v1/winter-prereg/me").contentType(MediaType.APPLICATION_JSON).content("{\"purchaseMailOptIn\":false}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void newApplicationIs201AndExistingIs200() throws Exception {
        UUID user = login();
        when(service.applyMember(eq(user), any())).thenReturn(new WinterPreregDtos.SubmitResult(true, app(true)));
        mvc.perform(post("/v1/winter-prereg").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"product\":\"BASIC\",\"privacyAgreed\":true,\"purchaseMailOptIn\":true,"
                                + "\"entryFrom\":\"email\",\"utmSource\":null}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.created").value(true))
                .andExpect(jsonPath("$.application.id").value(APP_ID.toString()))
                .andExpect(jsonPath("$.application.eventCode").value("winter-2027-1"))
                .andExpect(jsonPath("$.application.email").value("parent@example.com"))
                .andExpect(jsonPath("$.application.product").value("BASIC"))
                .andExpect(jsonPath("$.application.purchaseMailOptIn").value(true))
                .andExpect(jsonPath("$.application.createdAt").value("2026-12-28T09:30:00+09:00"))
                .andExpect(jsonPath("$.application.member").value(true));

        when(service.applyMember(eq(user), any())).thenReturn(new WinterPreregDtos.SubmitResult(false, app(true)));
        mvc.perform(post("/v1/winter-prereg").contentType(MediaType.APPLICATION_JSON).content("{\"privacyAgreed\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.created").value(false));
    }

    @Test
    void guestApplyNeedsNoLoginAndPassesTheBody() throws Exception {
        when(service.applyGuest(any())).thenReturn(new WinterPreregDtos.SubmitResult(true, app(false)));
        mvc.perform(post("/v1/winter-prereg/guest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"g@b.co\",\"verificationToken\":\"tok\",\"product\":null,"
                                + "\"privacyAgreed\":true,\"purchaseMailOptIn\":false}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.application.member").value(false));
        verify(service).applyGuest(new WinterPreregDtos.GuestRequest("g@b.co", "tok", null, true, false, null, null));
    }

    @Test
    void guestLookupNeedsNoLoginAndPassesTheToken() throws Exception {
        when(service.lookupGuest(any())).thenReturn(new WinterPreregDtos.GuestLookup(true, app(false), "key", null));
        mvc.perform(post("/v1/winter-prereg/guest/lookup").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"g@b.co\",\"verificationToken\":\"tok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(true))
                .andExpect(jsonPath("$.application.member").value(false))
                .andExpect(jsonPath("$.guestKey").value("key"));
        verify(service).lookupGuest(new WinterPreregDtos.GuestLookupRequest("g@b.co", "tok"));
    }

    @Test
    void guestMailAndCancelNeedNoLoginAndPassTheKey() throws Exception {
        when(service.guestUpdateMail(any())).thenReturn(new WinterPreregDtos.Mine(true, app(false)));
        mvc.perform(post("/v1/winter-prereg/guest/mail").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"guestKey\":\"k\",\"purchaseMailOptIn\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(true));
        verify(service).guestUpdateMail(new WinterPreregDtos.GuestMailRequest("k", false));
        mvc.perform(post("/v1/winter-prereg/guest/cancel").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"guestKey\":\"k\"}"))
                .andExpect(status().isNoContent());
        verify(service).guestCancel(new WinterPreregDtos.GuestKeyRequest("k"));
    }

    @Test
    void closedWindowIs409WithCode() throws Exception {
        when(service.applyGuest(any())).thenThrow(ApiException.contractError(ErrorCode.WINTER_PREREG_CLOSED,
                "사전 신청과 구매가 끝났어요."));
        mvc.perform(post("/v1/winter-prereg/guest").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.failure.code").value("WINTER_PREREG_CLOSED"))
                .andExpect(jsonPath("$.failure.safeDetail").value("사전 신청과 구매가 끝났어요."));
    }

    @Test
    void mineAndCancel() throws Exception {
        UUID user = login();
        when(service.mine(user)).thenReturn(new WinterPreregDtos.Mine(false, null));
        mvc.perform(get("/v1/winter-prereg/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(false))
                .andExpect(jsonPath("$.application").isEmpty());
        mvc.perform(delete("/v1/winter-prereg/me")).andExpect(status().isNoContent());
        verify(service).cancel(user);
    }

    @Test
    void purchaseMailChangePassesTheValue() throws Exception {
        UUID user = login();
        when(service.updatePurchaseMail(eq(user), any())).thenReturn(new WinterPreregDtos.Mine(true, null));
        mvc.perform(patch("/v1/winter-prereg/me").contentType(MediaType.APPLICATION_JSON).content("{\"purchaseMailOptIn\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applied").value(true));
        verify(service).updatePurchaseMail(user, new WinterPreregDtos.MailRequest(false));
    }
}
