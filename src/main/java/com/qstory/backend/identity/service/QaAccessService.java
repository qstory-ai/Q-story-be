package com.qstory.backend.identity.service;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.QaAccessStatus;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.identity.security.TokenVersionCheck;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QaAccessService {
    public record Access(String status, boolean canUseQa, boolean canManageAccounts) {}
    public record Account(UUID id, String loginId, String displayName, String email, QaAccessStatus status,
                          Instant requestedAt, Instant reviewedAt, UUID reviewedBy, boolean canManageAccounts) {
        static Account of(AppUser user) {
            return new Account(user.getId(), user.getLoginId(), user.getDisplayName(), user.getEmail(),
                    user.getQaAccessStatus(), user.getQaRequestedAt(), user.getQaReviewedAt(), user.getQaReviewedBy(), user.isQaAccountManager());
        }
    }
    public record Accounts(List<Account> items, boolean hasNext) {}
    public record Review(QaAccessStatus status, QaAccessStatus expectedStatus) {}

    private final AppUserRepository users;
    private final CurrentUserResolver current;
    private final TokenVersionCheck tokens;

    public QaAccessService(AppUserRepository users, CurrentUserResolver current, TokenVersionCheck tokens) {
        this.users = users;
        this.current = current;
        this.tokens = tokens;
    }

    @Transactional(readOnly = true)
    public Access access() {
        return accessOf(activeCaller());
    }

    /** 이 계정이 운영 계정이거나 승인된 QA 계정인가. 로그인한 사람이 아니라 id로 본다(모험대 요일 잠금). */
    @Transactional(readOnly = true)
    public boolean canUseQa(UUID userId) {
        return userId != null && users.findByIdAndDeletedAtIsNull(userId).map(user -> accessOf(user).canUseQa()).orElse(false);
    }

    /** 승인된 QA·직원 계정이거나 QA 공용 테스트 계정이면 true. 모험대 요일 잠금을 건너뛸지 정할 때 쓴다. */
    public boolean isQaOrTestAccount(UUID userId) {
        return userId != null && users.findByIdAndDeletedAtIsNull(userId)
                .map(user -> user.isQaTestAccount() || accessOf(user).canUseQa()).orElse(false);
    }

    private Access accessOf(AppUser user) {
        if (user.getRole() == Role.STAFF) return new Access("APPROVED", true, true);
        QaAccessStatus status = user.getQaAccessStatus();
        return new Access(status == null ? "NOT_REQUESTED" : status.name(), status == QaAccessStatus.APPROVED,
                status == QaAccessStatus.APPROVED && user.isQaAccountManager());
    }

    @Transactional
    public Access request() {
        AppUser user = users.lockActiveById(current.require().userId()).orElseThrow(QaAccessService::unauthenticated);
        if (user.getRole() == Role.STAFF || user.getQaAccessStatus() != null) return accessOf(user);
        user.setQaAccessStatus(QaAccessStatus.PENDING);
        user.setQaRequestedAt(Instant.now());
        return accessOf(users.save(user));
    }

    @Transactional(readOnly = true)
    public Accounts accounts(int page) {
        requireManager();
        if (page < 0) throw invalid("올바른 페이지를 요청해 주세요.");
        var result = users.findByQaAccessStatusIsNotNullAndDeletedAtIsNullOrderByQaRequestedAtDesc(PageRequest.of(page, 50));
        return new Accounts(result.getContent().stream().map(Account::of).toList(), result.hasNext());
    }

    @Transactional
    public Account review(UUID userId, Review request) {
        AppUser manager = requireManager();
        if (request == null || request.status() == null || request.expectedStatus() == null
                || request.status() == QaAccessStatus.PENDING) throw invalid("승인 상태를 확인해 주세요.");
        AppUser user = users.lockActiveById(userId).orElseThrow(() -> invalid("가입 신청을 찾을 수 없어요."));
        if (user.getRole() == Role.STAFF || user.isQaAccountManager() || user.getQaAccessStatus() == null) {
            throw invalid("관리자 계정은 이 목록에서 변경할 수 없어요.");
        }
        if (user.getQaAccessStatus() != request.expectedStatus()) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "다른 관리자가 상태를 변경했어요. 목록을 새로고침해 주세요.", 409);
        }
        if (request.status() == user.getQaAccessStatus()
                || request.status() == QaAccessStatus.REJECTED && user.getQaAccessStatus() != QaAccessStatus.PENDING
                || request.status() == QaAccessStatus.SUSPENDED && user.getQaAccessStatus() != QaAccessStatus.APPROVED) {
            throw invalid("현재 상태에서는 이 작업을 할 수 없어요.");
        }
        user.setQaAccessStatus(request.status());
        user.setQaReviewedAt(Instant.now());
        user.setQaReviewedBy(manager.getId());
        if (request.status() != QaAccessStatus.APPROVED) {
            user.setTokenVersion(user.getTokenVersion() + 1);
            tokens.evict(user.getId());
        }
        return Account.of(users.save(user));
    }

    /** 관리자 화면(계정 승인, 회원 메일) 공통 권한 확인. STAFF이거나 승인된 계정 관리자여야 한다. */
    @Transactional(readOnly = true)
    public AppUser requireManager() {
        AppUser user = activeCaller();
        if (user.getRole() != Role.STAFF && !(user.isQaAccountManager() && user.getQaAccessStatus() == QaAccessStatus.APPROVED)) {
            throw ApiException.contractError(ErrorCode.FORBIDDEN, "관리자만 가입 신청을 관리할 수 있어요.", 403);
        }
        return user;
    }

    private AppUser activeCaller() {
        return users.findByIdAndDeletedAtIsNull(current.require().userId()).orElseThrow(QaAccessService::unauthenticated);
    }

    /** Read the current database grant on every QA operation, including existing JWTs. */
    @Transactional(readOnly = true)
    public AppUser requireQa() {
        AppUser user = activeCaller();
        if (!accessOf(user).canUseQa()) {
            throw ApiException.contractError(ErrorCode.FORBIDDEN, "승인된 QA 계정만 사용할 수 있어요.", 403);
        }
        return user;
    }

    private static ApiException unauthenticated() {
        return ApiException.contractError(ErrorCode.UNAUTHENTICATED, "다시 로그인해 주세요.", 401);
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }
}
