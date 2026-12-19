package com.qstory.backend.identity.service;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.util.DigestUtil;
import com.qstory.backend.common.util.SecureTokenGenerator;
import com.qstory.backend.common.storage.SupabaseStorageClient;
import com.qstory.backend.common.util.TokenValidation;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.identity.OAuthProvider;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.dto.AuthResponse;
import com.qstory.backend.identity.dto.ChangePasswordRequest;
import com.qstory.backend.identity.dto.ConfirmPasswordResetRequest;
import com.qstory.backend.identity.dto.DeleteAccountRequest;
import com.qstory.backend.identity.dto.LoginRequest;
import com.qstory.backend.identity.dto.OAuthLoginRequest;
import com.qstory.backend.identity.dto.RequestPasswordResetRequest;
import com.qstory.backend.identity.dto.SignupOrganizationOwnerRequest;
import com.qstory.backend.identity.dto.UpdateProfileRequest;
import com.qstory.backend.identity.dto.UserSummary;
import com.qstory.backend.identity.entity.AccountDeletionFeedback;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.entity.PasswordResetToken;
import com.qstory.backend.identity.repository.AccountDeletionFeedbackRepository;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.repository.PasswordResetTokenRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.JwtService;
import com.qstory.backend.identity.security.TokenVersionCheck;
import com.qstory.backend.identity.service.oauth.GoogleOAuthVerifier;
import com.qstory.backend.identity.service.oauth.KakaoOAuthVerifier;
import com.qstory.backend.identity.util.AuthValidator;
import java.time.Duration;
import java.time.Instant;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import com.qstory.backend.voiceresearch.service.VoiceResearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    /** 의도적으로 짧게 유지한다 - 초대 토큰과 달리, 이 토큰은 계정의 비밀번호를 다시 쓸 수 있다. */
    private static final Duration PASSWORD_RESET_TTL = Duration.ofMinutes(30);

    /** 탈퇴 사유 - 자유 텍스트 대신 고정 목록으로 받아 통계를 낼 수 있게 한다. 문구는 프론트 MyPageDeleteAccountPage와 맞춰야 한다. */
    private static final Set<String> DELETE_REASON_CATEGORIES = Set.of(
            "이용료가 부담돼요", "아이가 흥미를 느끼지 못해요", "원하는 콘텐츠가 없어요", "다른 서비스를 이용해요", "기타");

    private static final int MAX_REASON_DETAIL_LENGTH = 2000;

    /**
     * 처음 로그인한 뒤 refresh로 이어 쓸 수 있는 기간. 지나면 refresh를 거절해 다시 로그인하게 한다 - 토큰이 한 번 새어 나가도
     * refresh만으로 영원히 살아 있지 않게 한다(보안 점검 M4).
     */
    static final Duration MAX_LOGIN_AGE = Duration.ofDays(180);

    /** 소셜 로그인으로 새로 만들 수 있는 역할 - Role.STAFF는 여기서 절대 만들어지지 않는다(signupStaff와 동일한 경계). */
    private static final Set<Role> OAUTH_SIGNUP_ROLES = Set.of(Role.DIRECTOR, Role.PARENT, Role.TUTOR);

    private final AppUserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final AccountDeletionFeedbackRepository accountDeletionFeedbackRepository;
    private final AuthValidator validator;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final GoogleOAuthVerifier googleOAuthVerifier;
    private final KakaoOAuthVerifier kakaoOAuthVerifier;
    private final SecureTokenGenerator tokenGenerator;
    private final SupabaseStorageClient storageClient;
    private final AppProperties config;
    private final VoiceResearchService voiceResearchService;
    private final AccountErasureService accountErasureService;
    private final UserSummaryFactory userSummaryFactory;
    private final ConsentService consentService;
    private final TokenVersionCheck tokenVersionCheck;
    private final TransactionTemplate transactionTemplate;
    private final EmailVerificationService emailVerification;
    private final PasswordResetMailService passwordResetMail;

    public AuthService(
            AppUserRepository userRepository, PasswordResetTokenRepository passwordResetTokenRepository,
            AccountDeletionFeedbackRepository accountDeletionFeedbackRepository,
            AuthValidator validator, PasswordEncoder passwordEncoder, JwtService jwtService,
            GoogleOAuthVerifier googleOAuthVerifier, KakaoOAuthVerifier kakaoOAuthVerifier,
            SecureTokenGenerator tokenGenerator, SupabaseStorageClient storageClient, AppProperties config,
            UserSummaryFactory userSummaryFactory, VoiceResearchService voiceResearchService,
            AccountErasureService accountErasureService, ConsentService consentService,
            TokenVersionCheck tokenVersionCheck, TransactionTemplate transactionTemplate,
            EmailVerificationService emailVerification, PasswordResetMailService passwordResetMail) {
        this.passwordResetMail = passwordResetMail;
        this.transactionTemplate = transactionTemplate;
        this.emailVerification = emailVerification;
        this.consentService = consentService;
        this.tokenVersionCheck = tokenVersionCheck;
        this.userRepository = userRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.accountDeletionFeedbackRepository = accountDeletionFeedbackRepository;
        this.validator = validator;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.googleOAuthVerifier = googleOAuthVerifier;
        this.kakaoOAuthVerifier = kakaoOAuthVerifier;
        this.tokenGenerator = tokenGenerator;
        this.storageClient = storageClient;
        this.config = config;
        this.voiceResearchService = voiceResearchService;
        this.accountErasureService = accountErasureService;
        this.userSummaryFactory = userSummaryFactory;
    }

    @Transactional
    public AuthResponse signupOrganizationOwner(SignupOrganizationOwnerRequest request) {
        return createAccount(Role.DIRECTOR, request);
    }

    /**
     * 반 코드 없이 가입하는 "독립" 학부모. 반 코드로 가입하는 학부모는 ClassService.join()이 만든다.
     */
    @Transactional
    public AuthResponse signupParent(SignupOrganizationOwnerRequest request) {
        return createAccount(Role.PARENT, request);
    }

    /** 선생님 - 셀프서비스 고객 역할. 이 계정이 등록한 학생은 tutor 패키지의 TutorStudent가 소유한다. */
    @Transactional
    public AuthResponse signupTutor(SignupOrganizationOwnerRequest request) {
        return createAccount(Role.TUTOR, request);
    }

    /**
     * STAFF 계정을 발급한다 - 내부 콘텐츠 제작 역할이다. AuthController의 X-Admin-Token으로
     * 게이트된 경로를 통해서만 도달할 수 있으며, 고객 대상 회원가입 폼으로는 절대 도달할 수
     * 없다; 이 분리가 왜 중요한지는 Role.java를 참고.
     */
    @Transactional
    public AuthResponse signupStaff(SignupOrganizationOwnerRequest request) {
        return createAccount(Role.STAFF, request);
    }

    @Transactional
    public AuthResponse signupQa(SignupOrganizationOwnerRequest request) {
        return createAccount(Role.QA, request);
    }

    private AuthResponse createAccount(Role role, SignupOrganizationOwnerRequest request) {
        return issueResponse(registerAccount(role, request, "SIGNUP"));
    }

    /**
     * 아이디·비밀번호 계정을 하나 만든다(검증 → 가입 동의 → 저장 → 동의 기록). 가입 화면뿐 아니라 반 코드로 들어오는
     * 학부모 가입(ClassService.join)도 같은 길을 쓴다 - consentSource는 동의 기록에 남는 출처.
     */
    @Transactional
    public AppUser registerAccount(Role role, SignupOrganizationOwnerRequest request, String consentSource) {
        validator.validateSignup(request);
        // 업무용 전화번호는 기관 관리자만 받는다. 형식이 틀리면 계정을 만들기 전에 거절한다.
        String workPhone = role == Role.DIRECTOR ? AuthValidator.normalizeWorkPhone(request.workPhone()) : null;
        // STAFF는 내부 계정이라 고객 약관 동의 대상이 아니다.
        boolean needsConsent = role != Role.STAFF && role != Role.QA;
        if (needsConsent) {
            consentService.requireSignupConsents(request.consents(), role);
        }
        String loginId = request.loginId().trim().toLowerCase();
        String email = request.email().trim().toLowerCase();
        // 이미 가입된 이메일은 새 고객 계정에 쓸 수 없다(158). 인증 코드 보내기에서도 막지만 토큰을 받은 뒤 다른 가입이 먼저 끝날 수 있다.
        if (needsConsent && userRepository.existsActiveEmail(email)) {
            throw ApiException.contractError(ErrorCode.EMAIL_ALREADY_REGISTERED, EmailVerificationService.EMAIL_TAKEN_MESSAGE);
        }
        // 이메일 인증(158) - 고객 계정만. 토큰은 이 트랜잭션에서 쓰이므로 가입이 실패하면 다시 쓸 수 있다.
        Instant emailVerifiedAt = needsConsent ? emailVerification.consume(email, request.emailVerificationToken()) : null;
        AppUser user = AppUser.builder()
                .role(role)
                .loginId(loginId)
                .email(email)
                .passwordHash(passwordEncoder.encode(request.password()))
                .displayName(request.displayName().trim())
                .workPhone(workPhone)
                .emailVerifiedAt(emailVerifiedAt)
                .createdAt(Instant.now())
                .build();
        if (role == Role.QA) {
            user.setQaAccessStatus(com.qstory.backend.identity.QaAccessStatus.PENDING);
            user.setQaRequestedAt(Instant.now());
        }
        user = userRepository.saveOrThrowDuplicate(user, "이미 사용 중인 아이디예요.");
        if (needsConsent) {
            consentService.recordSignup(user, request.consents(), consentSource);
        }
        return user;
    }

    public AuthResponse login(LoginRequest request) {
        validator.validateLogin(request);
        AppUser user = userRepository.findByLoginIdAndDeletedAtIsNull(request.loginId().trim().toLowerCase())
                .orElseThrow(() -> ApiException.contractError(ErrorCode.INVALID_CREDENTIALS, "아이디 또는 비밀번호가 올바르지 않아요."));
        if (user.getPasswordHash() == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw ApiException.contractError(ErrorCode.INVALID_CREDENTIALS, "아이디 또는 비밀번호가 올바르지 않아요.");
        }
        return issueResponse(user, rememberMeOrDefault(request.rememberMe()));
    }

    /**
     * 이미 이 provider+subject로 연결된 계정이 있으면 로그인(role은 무시), 없으면 role이 있어야만
     * 새 계정을 만든다(role 없이 처음 보는 identity가 들어오면 - 예: SignInStep처럼 role을 아예
     * 모르는 로그인 화면에서 온 요청 - OAUTH_ROLE_REQUIRED로 "먼저 가입해 주세요"라고 안내한다).
     *
     * <p>같은 이메일의 비밀번호 계정이 이미 있어도 자동으로 연결하지 않는다 - provider가 준
     * email claim만으로 계정을 합치면, 검증되지 않은(또는 검증 방식이 다른) 이메일 소유권을
     * 근거로 계정을 탈취할 수 있는 통로가 생긴다. 대신 명확히 실패시켜 기존 로그인으로 안내한다.
     */
    @Transactional
    public AuthResponse loginOrSignupWithOAuth(OAuthProvider provider, OAuthLoginRequest request) {
        if (request.token() == null || request.token().isBlank()) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "로그인 정보를 확인하지 못했어요.");
        }
        OAuthIdentity identity = resolveIdentity(provider, request.token());

        Optional<AppUser> existing =
                userRepository.findByOauthProviderAndOauthSubjectAndDeletedAtIsNull(provider, identity.subject());
        if (existing.isPresent()) {
            return issueResponse(existing.get(), rememberMeOrDefault(request.rememberMe()));
        }

        if (request.role() == null || !OAUTH_SIGNUP_ROLES.contains(request.role())) {
            throw ApiException.contractError(ErrorCode.OAUTH_ROLE_REQUIRED, "가입할 역할을 먼저 선택해 주세요.");
        }

        consentService.requireSignupConsents(request.consents(), request.role());
        String loginId = resolveLoginId(provider, identity);
        if (userRepository.existsByLoginId(loginId)) {
            throw ApiException.contractError(
                    ErrorCode.OAUTH_EMAIL_ALREADY_REGISTERED, "이미 이메일로 가입된 계정이에요. 아이디/비밀번호로 로그인해 주세요.", 409);
        }

        String displayName = identity.displayName() != null && !identity.displayName().isBlank()
                ? identity.displayName().trim()
                : "새 사용자";
        AppUser user = AppUser.builder()
                .role(request.role())
                .loginId(loginId)
                .email(identity.email() != null && !identity.email().isBlank() ? identity.email().trim().toLowerCase() : null)
                .oauthProvider(provider)
                .oauthSubject(identity.subject())
                .displayName(displayName)
                // 소셜 계정의 이메일은 제공자가 확인한 것으로 본다(158).
                .emailVerifiedAt(identity.email() != null && !identity.email().isBlank() ? Instant.now() : null)
                .createdAt(Instant.now())
                .build();
        user = userRepository.saveOrThrowDuplicate(user, "이미 등록된 계정이에요.");
        consentService.recordSignup(user, request.consents(), "OAUTH_SIGNUP");
        return issueResponse(user);
    }

    private record OAuthIdentity(String subject, String email, String displayName) {}

    private OAuthIdentity resolveIdentity(OAuthProvider provider, String token) {
        return switch (provider) {
            case GOOGLE -> {
                GoogleOAuthVerifier.GoogleIdentity identity = googleOAuthVerifier.verify(token);
                yield new OAuthIdentity(identity.subject(), identity.email(), identity.displayName());
            }
            case KAKAO -> {
                KakaoOAuthVerifier.KakaoIdentity identity = kakaoOAuthVerifier.verify(token);
                yield new OAuthIdentity(identity.subject(), identity.email(), identity.displayName());
            }
        };
    }

    private String resolveLoginId(OAuthProvider provider, OAuthIdentity identity) {
        if (identity.email() != null && !identity.email().isBlank()) {
            return identity.email().trim().toLowerCase();
        }
        // 카카오는 이메일 제공에 동의하지 않은 사용자라면 이메일이 없을 수 있다 - loginId는
        // not-null unique라 provider:subject 조합으로 대체한다(사람이 직접 보거나 입력하는
        // 값이 아니다).
        return provider.name().toLowerCase() + ":" + identity.subject();
    }

    /**
     * 지금 토큰과 같은 모드(로그인 유지 여부)로 새 토큰을 발급한다. role/orgId는 토큰이 아니라 DB에서 다시 읽는다 -
     * 탈퇴한 계정은 me()와 똑같이 401이다. 처음 로그인한 시각(authTime)은 새 토큰에 그대로 이어지고, MAX_LOGIN_AGE가
     * 지났으면 401로 다시 로그인하게 한다.
     */
    @Transactional(readOnly = true)
    public AuthResponse refresh(CurrentUser caller) {
        Instant authTime = caller.authTime();
        if (authTime != null && authTime.plus(MAX_LOGIN_AGE).isBefore(Instant.now())) {
            throw ApiException.contractError(ErrorCode.UNAUTHENTICATED, "다시 로그인해 주세요.", 401);
        }
        return issueResponse(requireActiveUser(caller.userId()), caller.rememberMe(), authTime);
    }

    public UserSummary me(CurrentUser caller) {
        return userSummaryFactory.of(requireActiveUser(caller.userId()));
    }

    @Transactional
    public UserSummary updateProfile(CurrentUser caller, UpdateProfileRequest request) {
        AppUser user = requireActiveUser(caller.userId());
        validator.validateDisplayName(request.displayName());
        user.setDisplayName(request.displayName().trim());
        // childName은 PARENT에게만 의미가 있다 - 다른 역할이 값을 보내도 조용히 무시한다(프론트가
        // 애초에 PARENT에게만 입력창을 보여주므로 여기서 에러로 되돌려줄 실익이 없다).
        if (user.getRole() == Role.PARENT) {
            String trimmed = request.childName() == null ? "" : request.childName().trim();
            if (trimmed.length() > 60) {
                throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "아이 이름이 너무 길어요.");
            }
            user.setChildName(trimmed.isEmpty() ? null : trimmed);
        }
        userRepository.save(user);
        return userSummaryFactory.of(user);
    }

    /**
     * Teacher profile photos are validated by content as well as MIME type before server-only storage upload.
     *
     * <p>Storage 업로드(최대 30초)는 트랜잭션 밖에서 먼저 하고, 계정 행은 그 뒤 짧은 트랜잭션에서 다시 읽어 바꾼다 -
     * 올리는 동안 DB 연결을 쥐고 있지 않게. 그 트랜잭션이 실패하면 방금 올린 파일을 지우고(고아 파일 방지), 이전 사진은
     * 커밋된 뒤에만 지운다.
     */
    public UserSummary uploadProfileImage(CurrentUser caller, MultipartFile image) {
        AppUser user = requireActiveUser(caller.userId());
        if (user.getRole() != Role.TUTOR) {
            throw ApiException.contractError(ErrorCode.FORBIDDEN, "선생님 계정만 프로필 이미지를 올릴 수 있어요.", 403);
        }
        if (image == null || image.isEmpty()) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "업로드할 이미지를 선택해 주세요.");
        }
        if (image.getSize() > 4L * 1024 * 1024) {
            throw ApiException.contractError(ErrorCode.PAYLOAD_TOO_LARGE, "프로필 이미지는 4MB 이하만 올릴 수 있어요.", 413);
        }
        String contentType = image.getContentType();
        if (!"image/jpeg".equals(contentType) && !"image/png".equals(contentType)) {
            throw ApiException.contractError(ErrorCode.UNSUPPORTED_CONTENT_TYPE, "JPG 또는 PNG 이미지만 올릴 수 있어요.", 415);
        }
        if (!config.supabase().configured() || config.supabase().profileImageBucket() == null
                || config.supabase().profileImageBucket().isBlank()) {
            throw ApiException.contractError(ErrorCode.STORAGE_FAILED, "프로필 이미지 저장소가 준비되지 않았어요.", 503);
        }

        byte[] bytes;
        BufferedImage decoded;
        try {
            bytes = image.getBytes();
            decoded = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException exception) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "이미지 파일을 읽을 수 없어요.");
        }
        if (decoded == null || decoded.getWidth() > 2048 || decoded.getHeight() > 2048) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "가로·세로 2048px 이하의 이미지를 올려 주세요.");
        }

        String extension = "image/png".equals(contentType) ? "png" : "jpg";
        String objectName = "profiles/" + user.getId() + "/" + UUID.randomUUID() + "." + extension;
        String bucket = config.supabase().profileImageBucket();
        if (!storageClient.upload(bucket, objectName, bytes, contentType)) {
            throw ApiException.contractError(ErrorCode.STORAGE_FAILED, "프로필 이미지를 저장하지 못했어요. 잠시 후 다시 시도해 주세요.", 502);
        }

        ProfileImageSwap swap;
        try {
            swap = transactionTemplate.execute(status -> {
                AppUser current = requireActiveUser(caller.userId());
                String previousObjectName = current.getProfileImageObjectName();
                current.setProfileImageObjectName(objectName);
                current.setProfileImageUrl(storageClient.publicObjectUrl(bucket, objectName));
                userRepository.save(current);
                return new ProfileImageSwap(previousObjectName, userSummaryFactory.of(current));
            });
        } catch (RuntimeException persistError) {
            storageClient.delete(bucket, objectName);
            throw persistError;
        }
        String previousObjectName = swap.previousObjectName();
        if (previousObjectName != null && previousObjectName.startsWith("profiles/" + user.getId() + "/")) {
            storageClient.delete(bucket, previousObjectName);
        }
        return swap.summary();
    }

    private record ProfileImageSwap(String previousObjectName, UserSummary summary) {}

    /** 비밀번호를 바꾸면 이 계정에 발급된 토큰(다른 기기)은 모두 무효가 된다 - 지금 기기는 돌려주는 새 토큰으로 이어 쓴다. */
    @Transactional
    public AuthResponse changePassword(CurrentUser caller, ChangePasswordRequest request) {
        AppUser user = requireActiveUser(caller.userId());
        QaTestAccountService.requireNotTestAccount(user, "QA 공용 테스트 계정은 비밀번호를 바꿀 수 없어요.");
        if (user.getPasswordHash() == null
                || request.currentPassword() == null
                || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw ApiException.contractError(ErrorCode.INVALID_CREDENTIALS, "현재 비밀번호가 올바르지 않아요.", 401);
        }
        validator.validatePassword(request.newPassword());
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        revokeIssuedTokens(user);
        userRepository.save(user);
        return issueResponse(user, caller.rememberMe());
    }

    /**
     * 회원 탈퇴 - 계정 행은 결제 기록 보관을 위해 남기되 익명화하고 딸린 데이터를 지운다(AccountErasureService).
     * 탈퇴 사유는 익명화 전에 먼저 저장한다(AccountDeletionFeedback).
     */
    @Transactional
    public void deleteAccount(CurrentUser caller, DeleteAccountRequest request) {
        String reasonCategory = request.reasonCategory() == null ? "" : request.reasonCategory().trim();
        if (!DELETE_REASON_CATEGORIES.contains(reasonCategory)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "탈퇴 사유를 선택해 주세요.");
        }
        String reasonDetail = request.reasonDetail() == null ? "" : request.reasonDetail().trim();
        if (reasonDetail.length() > MAX_REASON_DETAIL_LENGTH) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "입력한 내용이 너무 길어요.");
        }

        AppUser user = requireActiveUser(caller.userId());
        QaTestAccountService.requireNotTestAccount(user, "QA 공용 테스트 계정은 탈퇴할 수 없어요.");
        if (user.getRole() == Role.PARENT) {
            try {
                voiceResearchService.withdrawForDeletedAccount(user.getId());
            } catch (RuntimeException storageFailure) {
                // 녹음 정리가 실패해도 탈퇴는 막지 않는다 - 계정 연결은 남아 있어 만료 정리 작업이 이어서 지운다.
                log.warn("account-delete.voice-research-cleanup-failed userId={}", user.getId(), storageFailure);
            }
        }

        accountDeletionFeedbackRepository.save(AccountDeletionFeedback.builder()
                .userId(user.getId())
                .role(user.getRole().name())
                .reasonCategory(reasonCategory)
                .reasonDetail(reasonDetail.isEmpty() ? null : reasonDetail)
                .createdAt(Instant.now())
                .build());

        accountErasureService.erase(user);
    }

    private AppUser requireActiveUser(UUID userId) {
        return userRepository.findByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> ApiException.contractError(ErrorCode.UNAUTHENTICATED, "로그인이 필요해요.", 401));
    }

    /**
     * loginId가 실제 계정과 일치하든 아니든, 호출자 입장에서는 항상 성공한 것처럼 보인다 -
     * 여기서 "그런 계정 없음" 응답을 준다면 누구든 어떤 이메일이 등록되어 있는지 조사할 수
     * 있게 된다.
     *
     * <p>계정이 있으면 30분짜리 토큰을 저장하고, 커밋 뒤 계정 이메일로 재설정 링크를 보낸다(PasswordResetMailService).
     * 메일은 별도 풀에서 나가므로 응답 시간으로도 계정이 있는지 알 수 없다. 원본 토큰은 어떤 레벨로도 로그에 남기지
     * 않는다(보안 점검 L11 - 로그가 Loki로 나간다).
     */
    @Transactional
    public void requestPasswordReset(RequestPasswordResetRequest request) {
        if (request.loginId() == null || request.loginId().isBlank()) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "아이디를 입력해 주세요.");
        }
        userRepository.findByLoginIdAndDeletedAtIsNull(request.loginId().trim().toLowerCase()).ifPresent(user -> {
            String rawToken = tokenGenerator.generate();
            passwordResetTokenRepository.save(PasswordResetToken.builder()
                    .user(user)
                    .tokenHash(DigestUtil.sha256Hex(rawToken))
                    .expiresAt(Instant.now().plus(PASSWORD_RESET_TTL))
                    .createdAt(Instant.now())
                    .build());
            // 원본 토큰은 어떤 로그 레벨로도 남기지 않는다(보안 점검 L11). 메일은 커밋 뒤 별도 풀에서 보낸다(158).
            passwordResetMail.sendAfterCommit(user.getId(), user.getEmail(), rawToken, PASSWORD_RESET_TTL.toMinutes());
        });
    }

    @Transactional
    public AuthResponse confirmPasswordReset(ConfirmPasswordResetRequest request) {
        if (request.token() == null || request.token().isBlank()) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "재설정 링크가 올바르지 않아요.");
        }
        validator.validatePassword(request.newPassword());

        PasswordResetToken token = passwordResetTokenRepository.findByTokenHash(DigestUtil.sha256Hex(request.token()))
                .orElseThrow(() -> ApiException.contractError(
                        ErrorCode.INVALID_PASSWORD_RESET_TOKEN, "재설정 링크가 올바르지 않거나 만료됐어요.", 410));
        TokenValidation.requireUsable(token.getUsedAt(), token.getExpiresAt(),
                ErrorCode.INVALID_PASSWORD_RESET_TOKEN, "재설정 링크가 올바르지 않거나 만료됐어요.", 410);
        token.setUsedAt(Instant.now());
        passwordResetTokenRepository.save(token);

        AppUser user = token.getUser();
        if (user.getDeletedAt() != null) {
            throw ApiException.contractError(
                    ErrorCode.INVALID_PASSWORD_RESET_TOKEN, "재설정 링크가 올바르지 않거나 만료됐어요.", 410);
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        revokeIssuedTokens(user);
        userRepository.save(user);
        return issueResponse(user);
    }

    /** rememberMe 필드를 보내지 않는 예전 클라이언트는 이전과 같은 장기 토큰을 받는다. */
    private static boolean rememberMeOrDefault(Boolean rememberMe) {
        return rememberMe == null || rememberMe;
    }

    /** 회원가입·비밀번호 재설정 - 모드를 고르는 화면이 아니라서 로그인 유지로 발급한다. */
    private AuthResponse issueResponse(AppUser user) {
        return issueResponse(user, true);
    }

    private AuthResponse issueResponse(AppUser user, boolean rememberMe) {
        return issueResponse(user, rememberMe, null);
    }

    /** authTime이 null이면 지금이 처음 로그인한 시각이다. */
    public AuthResponse issueResponse(AppUser user, boolean rememberMe, Instant authTime) {
        CurrentUser currentUser = new CurrentUser(
                user.getId(), user.getRole(), user.getOrganization() == null ? null : user.getOrganization().getId(),
                rememberMe, user.getTokenVersion(), authTime);
        return new AuthResponse(jwtService.issue(currentUser), userSummaryFactory.of(user));
    }

    /** 이 계정에 지금까지 발급한 토큰을 모두 무효로 한다 - 엔티티 값으로 올려야 같은 트랜잭션의 save가 옛 값으로 덮지 않는다. */
    private void revokeIssuedTokens(AppUser user) {
        user.setTokenVersion(user.getTokenVersion() + 1);
        tokenVersionCheck.evict(user.getId());
    }
}
