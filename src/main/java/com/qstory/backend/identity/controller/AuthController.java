package com.qstory.backend.identity.controller;
import com.qstory.backend.identity.repository.LoginLogRepository;
import com.qstory.backend.identity.service.AuthService;
import com.qstory.backend.identity.service.EmailVerificationService;

import com.qstory.backend.common.util.AdminTokenGuard;
import com.qstory.backend.identity.dto.AuthResponse;
import com.qstory.backend.identity.dto.ChangePasswordRequest;
import com.qstory.backend.identity.dto.ConfirmPasswordResetRequest;
import com.qstory.backend.identity.dto.DeleteAccountRequest;
import com.qstory.backend.identity.dto.EmailVerificationConfirmRequest;
import com.qstory.backend.identity.dto.EmailVerificationRequest;
import com.qstory.backend.identity.dto.EmailVerificationResponses;
import com.qstory.backend.identity.dto.LoginRequest;
import com.qstory.backend.identity.dto.RequestPasswordResetRequest;
import com.qstory.backend.identity.dto.SignupOrganizationOwnerRequest;
import com.qstory.backend.identity.dto.UpdateProfileRequest;
import com.qstory.backend.identity.dto.UserSummary;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.ratelimit.RateLimitRule;
import com.qstory.backend.ratelimit.RateLimitService;
import java.util.Locale;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/**
 * 회원가입/로그인/whoami. 반 코드로 가입하는 학부모 회원가입은 ClassController(POST
 * /v1/classes/join)에 있다 - 이 컨트롤러의 signup/parent는 반 코드 없이 가입하는 "독립" 학부모용이다.
 */
@Tag(name = "Auth", description = "Organization-owner/staff signup, role-agnostic login, and current-user lookup")
@RestController
public class AuthController {

    private final AuthService authService;
    private final CurrentUserResolver currentUserResolver;
    private final AdminTokenGuard adminTokenGuard;
    private final RateLimitService rateLimitService;
    private final LoginLogRepository loginLog;
    private final EmailVerificationService emailVerification;

    public AuthController(
            AuthService authService, CurrentUserResolver currentUserResolver, AdminTokenGuard adminTokenGuard,
            RateLimitService rateLimitService, LoginLogRepository loginLog, EmailVerificationService emailVerification) {
        this.emailVerification = emailVerification;
        this.authService = authService;
        this.currentUserResolver = currentUserResolver;
        this.adminTokenGuard = adminTokenGuard;
        this.rateLimitService = rateLimitService;
        this.loginLog = loginLog;
    }

    @Operation(summary = "Is signup email verification on",
            description = "enabled=true when qstory.email-verification.required is on and SMTP is configured. The signup "
                    + "form shows the code step only then; otherwise signups need no emailVerificationToken.")
    @GetMapping("/v1/auth/email-verification")
    public EmailVerificationResponses.Status emailVerificationStatus() {
        return emailVerification.status();
    }

    @Operation(summary = "Send a 6-digit signup verification code",
            description = "One code per address every 60s, 5 per hour. The code is valid for 10 minutes. 503 when mail is "
                    + "off or sending failed. Optional purpose=winter-prereg sends a winter pre-registration code whenever SMTP "
                    + "is configured, even if signup verification is not required.")
    @PostMapping("/v1/auth/email-verification")
    public EmailVerificationResponses.Sent sendEmailVerification(@RequestBody EmailVerificationRequest request) {
        return emailVerification.send(request.email(), request.purpose());
    }

    @Operation(summary = "Confirm the code",
            description = "Returns a 30-minute verificationToken to send as emailVerificationToken on signup. A code allows "
                    + "5 wrong tries.")
    @PostMapping("/v1/auth/email-verification/confirm")
    public EmailVerificationResponses.Verified confirmEmailVerification(@RequestBody EmailVerificationConfirmRequest request) {
        return emailVerification.confirm(request.email(), request.code());
    }

    @Operation(summary = "Sign up as an organization owner",
            description = "Creates a DIRECTOR account with no organization yet - call POST /v1/organizations next.")
    @PostMapping("/v1/auth/signup/organization")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse signupOrganizationOwner(@RequestBody SignupOrganizationOwnerRequest request) {
        return authService.signupOrganizationOwner(request);
    }

    @Operation(summary = "Sign up as an independent parent",
            description = "Creates a PARENT account with no organization/class - for a parent whose child isn't "
                    + "enrolled in a partnered kindergarten. Access to entitlement-gated stories then depends only "
                    + "on this account's own subscription (see EntitlementService), never an organization's.")
    @PostMapping("/v1/auth/signup/parent")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse signupParent(@RequestBody SignupOrganizationOwnerRequest request) {
        return authService.signupParent(request);
    }

    @Operation(summary = "Sign up as a tutor",
            description = "Creates a TUTOR account - a self-service role for a home-visit/1:1 tutor. No "
                    + "organization/class; the tutor manages their own student roster (see TutorController).")
    @PostMapping("/v1/auth/signup/tutor")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse signupTutor(@RequestBody SignupOrganizationOwnerRequest request) {
        return authService.signupTutor(request);
    }

    @Operation(summary = "Sign up an internal content-authoring account",
            description = "Creates a STAFF account - the role StoryAuthoringController/NarrationRerenderController "
                    + "require. Not reachable from the app; gated by the same X-Admin-Token shared secret as "
                    + "POST /v1/admin/stories/import, so only whoever holds that secret can mint one.")
    @PostMapping("/v1/auth/signup/staff")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse signupStaff(
            @Parameter(in = ParameterIn.HEADER, name = "X-Admin-Token", required = true,
                    description = "Shared secret, must equal qstory.admin.token") HttpServletRequest httpRequest,
            @RequestBody SignupOrganizationOwnerRequest request) {
        adminTokenGuard.require(httpRequest);
        return authService.signupStaff(request);
    }

    @PostMapping("/v1/auth/signup/qa")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse signupQa(@RequestBody SignupOrganizationOwnerRequest request) {
        return authService.signupQa(request);
    }

    @Operation(summary = "Log in", description = "loginId is the free-form id the user chose at signup. rememberMe "
            + "(default true) picks the token lifetime: true = qstory.auth.remember-me-ttl-days, false = "
            + "qstory.auth.session-ttl-hours.")
    @PostMapping("/v1/auth/login")
    public AuthResponse login(HttpServletRequest httpRequest, @RequestBody LoginRequest request) {
        // 비밀번호 대입 막기(보안 점검 M2) - 주소별 상한은 RateLimitFilter, 여기서는 (주소, 아이디)와 아이디 하나를 센다.
        String loginId = request.loginId() == null ? "" : request.loginId().trim().toLowerCase(Locale.ROOT);
        if (loginId.length() > 100) loginId = loginId.substring(0, 100);
        if (!loginId.isEmpty()) {
            rateLimitService.enforce(RateLimitRule.LOGIN_ACCOUNT, rateLimitService.clientIp(httpRequest) + "|" + loginId);
            rateLimitService.enforce(RateLimitRule.LOGIN_ID, loginId);
        }
        AuthResponse response = authService.login(request);
        loginLog.record(response, "PASSWORD");
        return response;
    }

    @Operation(summary = "Renew the current token",
            description = "Requires a valid (unexpired) token. Returns a fresh token with the same rememberMe mode "
                    + "and a full lifetime. 401 if the token is missing/expired or the account was deleted.")
    @PostMapping("/v1/auth/refresh")
    public AuthResponse refresh() {
        AuthResponse response = authService.refresh(currentUserResolver.require());
        loginLog.record(response, "REFRESH");
        return response;
    }

    @Operation(summary = "Get the current logged-in user")
    @GetMapping("/v1/auth/me")
    public UserSummary me() {
        return authService.me(currentUserResolver.require());
    }

    @Operation(summary = "Update the current user's profile",
            description = "displayName is required for every role. childName is only stored for PARENT accounts "
                    + "and silently ignored for any other role.")
    @PostMapping("/v1/auth/me/profile")
    public UserSummary updateProfile(@RequestBody UpdateProfileRequest request) {
        return authService.updateProfile(currentUserResolver.require(), request);
    }

    @Operation(summary = "Upload a tutor profile image", description = "TUTOR only. JPG/PNG, up to 4MB and 2048px per side.")
    @PostMapping(value = "/v1/auth/me/profile-image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UserSummary uploadProfileImage(@RequestParam("image") MultipartFile image) {
        return authService.uploadProfileImage(currentUserResolver.require(), image);
    }

    @Operation(summary = "Change the current user's password",
            description = "Requires the current password, unlike password-reset/confirm which is for a forgotten "
                    + "password via email token. Every token issued before (other devices included) stops working; "
                    + "the response carries a fresh token for this device.")
    @PostMapping("/v1/auth/me/password")
    public AuthResponse changePassword(@RequestBody ChangePasswordRequest request) {
        return authService.changePassword(currentUserResolver.require(), request);
    }

    @Operation(summary = "Delete (soft-delete) the current user's account",
            description = "Records an exit-survey reason, then blocks the account from logging in again. Not a "
                    + "hard delete - other tables (password reset tokens, tutor students, story completions) still "
                    + "reference this row.")
    @PostMapping("/v1/auth/me/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount(@RequestBody DeleteAccountRequest request) {
        authService.deleteAccount(currentUserResolver.require(), request);
    }

    @Operation(summary = "Request a password reset",
            description = "Always responds 200 regardless of whether loginId matches an account, so this can't be "
                    + "used to probe which emails are registered. When the account exists, a one-time link "
                    + "(QSTORY_WEB_BASE_URL/reset-password?token=..., valid 30 minutes) is emailed to the account's "
                    + "address after the request commits. The token is never logged.")
    @PostMapping("/v1/auth/password-reset/request")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestPasswordReset(@RequestBody RequestPasswordResetRequest request) {
        authService.requestPasswordReset(request);
    }

    @Operation(summary = "Complete a password reset",
            description = "token is the one-time secret from requestPasswordReset. Logs the caller in on success, "
                    + "same as signup/login.")
    @PostMapping("/v1/auth/password-reset/confirm")
    public AuthResponse confirmPasswordReset(@RequestBody ConfirmPasswordResetRequest request) {
        return authService.confirmPasswordReset(request);
    }
}
