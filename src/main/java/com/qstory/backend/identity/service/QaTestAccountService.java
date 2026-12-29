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
import com.qstory.backend.common.util.ChildAge;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.winterorder.WinterOrderService;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * QA 공용 테스트 계정(167). 역할마다 한 개(보호자·선생님·기관)를 서버에 두고, 승인된 QA가 부르면 그 계정 세션을 내준다.
 * 비밀번호는 아무도 모르는 임의 값이다. 로그인 화면으로는 들어갈 수 없고 이 길로만 세션을 받는다.
 * 계정이 없으면 처음 부를 때 만든다. 선생님 계정은 기관 계정의 기관에 소속시킨다.
 * 보호자는 두 개다. PARENT는 이용권 없는 상태(사전 신청·구매 확인용), PARENT_PASS는 겨울방학 이용권이 열린 상태(모험대 확인용)다.
 * PARENT_PASS 이용권은 세션을 줄 때마다 WinterOrderService가 확인해 없거나 끝났으면 다시 연다.
 * 세션을 줄 때마다 필수 동의 기록(기관 계정은 기관 보호자 동의 확인까지)이 있는지 보고 없으면 남긴다. 동의 화면에 막히지 않게 하려는 것이다.
 * 보호자 계정은 아이가 하나도 없으면 테스트 아이를 하나 만든다. 홈 모험대 카드·모험록처럼 아이가 있어야 뜨는 화면을 바로 보려는 것이다.
 * QA가 아이를 지우거나 더 만들어도 그대로 둔다. 하나도 없을 때만 다시 만든다.
 */
@Service
public class QaTestAccountService {
    public record Session(String role, AuthResponse auth) {}

    /** QA 화면이 고르는 테스트 계정. 계정 역할(role)과 아이디·이름이 하나씩 붙는다. */
    enum Kind {
        PARENT(Role.PARENT, "qa-test-parent", "QA 보호자"),
        PARENT_PASS(Role.PARENT, "qa-test-parent-pass", "QA 보호자(이용권)"),
        TUTOR(Role.TUTOR, "qa-test-tutor", "QA 선생님"),
        DIRECTOR(Role.DIRECTOR, "qa-test-director", "QA 원장");

        final Role role;
        final String loginId;
        final String displayName;

        Kind(Role role, String loginId, String displayName) {
            this.role = role;
            this.loginId = loginId;
            this.displayName = displayName;
        }
    }
    static final String ORGANIZATION_NAME = "QA 테스트 기관";
    static final String CHILD_NAME = "QA 아이";
    /** fe entities/child/model/avatars.ts CHILD_AVATARS[0].key. */
    static final String CHILD_AVATAR_KEY = "fox";
    /** 그림책 모험대 대상(6-7세)에 맞춘 나이. 출생연도는 올해에서 이만큼 뺀다. */
    static final int CHILD_AGE = 6;

    private final QaAccessService qaAccess;
    private final AuthService auth;
    private final AppUserRepository users;
    private final OrganizationRepository organizations;
    private final OrganizationTutorService organizationTutors;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate tx;
    private final WinterOrderService winterOrders;
    private final ConsentService consents;
    private final ChildRepository children;

    public QaTestAccountService(QaAccessService qaAccess, AuthService auth, AppUserRepository users,
            OrganizationRepository organizations, OrganizationTutorService organizationTutors,
            PasswordEncoder passwordEncoder, TransactionTemplate tx, WinterOrderService winterOrders,
            ConsentService consents, ChildRepository children) {
        this.winterOrders = winterOrders;
        this.consents = consents;
        this.children = children;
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
        Kind kind = parse(rawRole);
        // 두 QA가 동시에 처음 부르면 계정을 두 번 만들 수 있어 만드는 구간만 줄 세운다.
        synchronized (this) {
            AppUser user = tx.execute(status -> ensure(kind));
            // 이용권은 따로 트랜잭션을 열어 잠근다. 계정이 먼저 저장돼 있어야 해서 계정 트랜잭션 뒤에 부른다.
            if (kind == Kind.PARENT_PASS) winterOrders.ensureTestPass(user);
            return tx.execute(status -> new Session(kind.name(), auth.issueResponse(user, false, null)));
        }
    }

    static Kind parse(String rawRole) {
        if (rawRole != null) {
            try {
                return Kind.valueOf(rawRole.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // 아래 400으로 간다.
            }
        }
        throw ApiException.contractError(ErrorCode.VALIDATION_FAILED,
                "역할은 PARENT, PARENT_PASS, TUTOR, DIRECTOR 중 하나여야 해요.");
    }

    AppUser ensure(Kind kind) {
        Role role = kind.role;
        AppUser user = users.findByLoginIdAndDeletedAtIsNull(kind.loginId).orElseGet(() -> create(kind));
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
        if (role == Role.DIRECTOR) ensureOrganizationAck(user);
        consents.recordQaTestAccount(user);
        if (role == Role.PARENT) ensureChild(user);
        if (role == Role.TUTOR) {
            Organization organization = ensure(Kind.DIRECTOR).getOrganization();
            organizationTutors.linkTutor(organization, user, null);
        }
        return user;
    }

    /** 원장 계정의 다시 동의 화면(ORG_GUARDIAN_ACK)은 기관 행을 본다. 예전에 확인 없이 만든 테스트 기관도 여기서 채운다. */
    private void ensureOrganizationAck(AppUser director) {
        Organization organization = director.getOrganization();
        if (organization.getGuardianConsentAckAt() != null) return;
        organization.setGuardianConsentAckAt(Instant.now());
        organization.setGuardianConsentAckVersion(ConsentService.QA_TEST_VERSION);
        organization.setGuardianConsentAckBy(director.getId());
        organizations.save(organization);
        consents.recordOrganizationGuardianAck(director.getId(), ConsentService.QA_TEST_VERSION, ConsentService.QA_TEST_SOURCE);
    }

    private void ensureChild(AppUser parent) {
        if (!children.findByParent_IdOrderByCreatedAtAsc(parent.getId()).isEmpty()) return;
        int birthYear = ChildAge.currentYear() - CHILD_AGE;
        Instant now = Instant.now();
        children.save(Child.builder()
                .parent(parent)
                .name(CHILD_NAME)
                .birthYear(birthYear)
                .ageBand(ChildAge.parentBand(birthYear))
                .avatarKey(CHILD_AVATAR_KEY)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    private AppUser create(Kind kind) {
        String loginId = kind.loginId;
        return users.saveOrThrowDuplicate(AppUser.builder()
                .role(kind.role)
                .loginId(loginId)
                .email(loginId + "@qstory.invalid")
                .passwordHash(passwordEncoder.encode(UUID.randomUUID().toString() + UUID.randomUUID()))
                .displayName(kind.displayName)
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
