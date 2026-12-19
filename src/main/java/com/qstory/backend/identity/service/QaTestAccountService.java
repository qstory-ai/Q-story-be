package com.qstory.backend.identity.service;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.dto.AuthResponse;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.org.repository.OrganizationRepository;
import com.qstory.backend.org.tutor.service.OrganizationTutorService;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * QA 공용 테스트 계정(167). 역할마다 한 개(보호자·선생님·기관)를 서버에 두고, 승인된 QA가 부르면 그 계정 세션을 내준다.
 * 비밀번호는 아무도 모르는 임의 값이다. 로그인 화면으로는 들어갈 수 없고 이 길로만 세션을 받는다.
 * 계정이 없으면 처음 부를 때 만든다. 선생님 계정은 기관 계정의 기관에 소속시킨다.
 */
@Service
public class QaTestAccountService {
    public record Session(String role, AuthResponse auth) {}

    static final Map<Role, String> LOGIN_IDS = Map.of(
            Role.PARENT, "qa-test-parent",
            Role.TUTOR, "qa-test-tutor",
            Role.DIRECTOR, "qa-test-director");
    private static final Map<Role, String> NAMES = Map.of(
            Role.PARENT, "QA 보호자",
            Role.TUTOR, "QA 선생님",
            Role.DIRECTOR, "QA 원장");
    static final String ORGANIZATION_NAME = "QA 테스트 기관";

    private final QaAccessService qaAccess;
    private final AuthService auth;
    private final AppUserRepository users;
    private final OrganizationRepository organizations;
    private final OrganizationTutorService organizationTutors;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate tx;

    public QaTestAccountService(QaAccessService qaAccess, AuthService auth, AppUserRepository users,
            OrganizationRepository organizations, OrganizationTutorService organizationTutors,
            PasswordEncoder passwordEncoder, TransactionTemplate tx) {
        this.qaAccess = qaAccess;
        this.auth = auth;
        this.users = users;
        this.organizations = organizations;
        this.organizationTutors = organizationTutors;
        this.passwordEncoder = passwordEncoder;
        this.tx = tx;
    }

    /** 승인된 QA만. 세션은 로그인 유지 없이(rememberMe=false) 발급해 iframe을 닫으면 끝나게 한다. */
    public Session session(String rawRole) {
        qaAccess.requireQa();
        Role role = parse(rawRole);
        // 두 QA가 동시에 처음 부르면 계정을 두 번 만들 수 있어 만드는 구간만 줄 세운다.
        synchronized (this) {
            return tx.execute(status -> {
                AppUser user = ensure(role);
                return new Session(role.name(), auth.issueResponse(user, false, null));
            });
        }
    }

    static Role parse(String rawRole) {
        if (rawRole != null) {
            try {
                Role role = Role.valueOf(rawRole.trim().toUpperCase());
                if (LOGIN_IDS.containsKey(role)) return role;
            } catch (IllegalArgumentException ignored) {
                // 아래 400으로 간다.
            }
        }
        throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "역할은 PARENT, TUTOR, DIRECTOR 중 하나여야 해요.");
    }

    AppUser ensure(Role role) {
        AppUser user = users.findByLoginIdAndDeletedAtIsNull(LOGIN_IDS.get(role)).orElseGet(() -> create(role));
        // 같은 아이디를 실제 고객이 먼저 쓰고 있으면 그 계정 세션을 내주면 안 된다.
        if (!user.isQaTestAccount() || user.getRole() != role) {
            throw ApiException.contractError(ErrorCode.LOGIN_ID_ALREADY_REGISTERED, "QA 테스트 계정 아이디를 다른 계정이 쓰고 있어요. 관리자에게 알려 주세요.");
        }
        if (role == Role.DIRECTOR && user.getOrganization() == null) {
            Organization organization = organizations.save(Organization.builder()
                    .name(ORGANIZATION_NAME)
                    .institutionType("유치원")
                    .createdAt(Instant.now())
                    .build());
            user.setOrganization(organization);
            user = users.save(user);
        }
        if (role == Role.TUTOR) {
            Organization organization = ensure(Role.DIRECTOR).getOrganization();
            organizationTutors.linkTutor(organization, user, null);
        }
        return user;
    }

    private AppUser create(Role role) {
        String loginId = LOGIN_IDS.get(role);
        return users.saveOrThrowDuplicate(AppUser.builder()
                .role(role)
                .loginId(loginId)
                .email(loginId + "@qstory.invalid")
                .passwordHash(passwordEncoder.encode(UUID.randomUUID().toString() + UUID.randomUUID()))
                .displayName(NAMES.get(role))
                .emailVerifiedAt(Instant.now())
                .qaTestAccount(true)
                .createdAt(Instant.now())
                .build(), "QA 테스트 계정 아이디가 이미 있어요.");
    }

    /** 공용 계정이라 한 사람이 바꾸면 다른 QA 세션이 모두 끊긴다. 비밀번호 변경·탈퇴·실결제 앞에서 부른다. */
    public static void requireNotTestAccount(AppUser user, String message) {
        if (user != null && user.isQaTestAccount()) {
            throw ApiException.contractError(ErrorCode.FORBIDDEN, message, 403);
        }
    }
}
