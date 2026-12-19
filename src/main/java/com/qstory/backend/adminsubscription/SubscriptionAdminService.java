package com.qstory.backend.adminsubscription;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.service.QaAccessService;
import com.qstory.backend.org.SubscriptionStatus;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.org.repository.OrganizationRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 관리자 화면의 이용권 관리. 개인(보호자·선생님) 이용권과 기관 이용권을 찾아보고, 결제 없이 주기·연장·끝내기를 한다.
 *
 * <p>권한은 회원 메일과 같은 QaAccessService.requireManager()다. 바꿀 때마다 사유를 받고 바꾸기 전과 후를 subscription_admin_log에
 * 남긴다. 화면에서 본 만료 시각(expectedExpiresAt)이 지금 값과 다르면 다른 관리자나 결제가 먼저 바꾼 것이므로 409로 막는다.
 * 이용권 확인(EntitlementService)은 매 요청마다 DB를 다시 읽으므로 바꾼 내용은 다음 요청부터 바로 적용된다.
 */
@Service
public class SubscriptionAdminService {

    static final int MAX_DAYS = 366;
    static final int MAX_SEATS = 10_000;
    static final int MAX_REASON = 200;

    public record Item(SubscriptionTarget kind, UUID id, String name, String detail, SubscriptionStatus status,
                       boolean active, Instant expiresAt, Integer seats, Instant updatedAt, boolean qaTestAccount) {}
    public record Page<T>(List<T> items, boolean hasNext) {}
    public record Change(SubscriptionAction action, Integer days, Integer seats, String reason, Instant expectedExpiresAt) {}

    private final QaAccessService access;
    private final SubscriptionAdminRepository repository;
    private final AppUserRepository users;
    private final OrganizationRepository organizations;
    private final Clock clock;

    @Autowired
    public SubscriptionAdminService(QaAccessService access, SubscriptionAdminRepository repository,
            AppUserRepository users, OrganizationRepository organizations) {
        this(access, repository, users, organizations, Clock.systemUTC());
    }

    SubscriptionAdminService(QaAccessService access, SubscriptionAdminRepository repository,
            AppUserRepository users, OrganizationRepository organizations, Clock clock) {
        this.access = access;
        this.repository = repository;
        this.users = users;
        this.organizations = organizations;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<Item> search(SubscriptionTarget kind, String query, int page) {
        access.requireManager();
        if (kind == null) throw invalid("개인 또는 기관을 골라 주세요.");
        if (page < 0) throw invalid("올바른 페이지를 요청해 주세요.");
        if (query != null && query.length() > 100) throw invalid("검색어는 100자까지 쓸 수 있어요.");
        Instant now = clock.instant();
        return page(repository.search(kind, query, page).stream().map(row -> item(row, now)).toList());
    }

    @Transactional(readOnly = true)
    public Page<SubscriptionAdminRepository.Log> logs(SubscriptionTarget kind, UUID targetId, int page) {
        access.requireManager();
        if (page < 0) throw invalid("올바른 페이지를 요청해 주세요.");
        return page(repository.logs(kind, targetId, page));
    }

    @Transactional
    public Item change(SubscriptionTarget kind, UUID id, Change request) {
        AppUser manager = access.requireManager();
        if (kind == null || id == null) throw invalid("바꿀 이용권을 골라 주세요.");
        String reason = validate(request);
        Instant now = clock.instant();

        State before;
        State after;
        if (kind == SubscriptionTarget.PERSONAL) {
            AppUser user = users.lockActiveById(id).orElseThrow(() -> notFound("계정을 찾을 수 없어요."));
            if (user.getRole() != Role.PARENT && user.getRole() != Role.TUTOR) {
                throw invalid("개인 이용권은 보호자와 선생님 계정에만 줄 수 있어요.");
            }
            before = new State(user.getSubscriptionStatus(), user.getSubscriptionExpiresAt(), null);
            after = apply(before, request, now, false);
            user.setSubscriptionStatus(after.status());
            user.setSubscriptionExpiresAt(after.expiresAt());
            user.setSubscriptionUpdatedAt(now);
            users.saveAndFlush(user);
        } else {
            Organization organization = organizations.lockById(id).orElseThrow(() -> notFound("기관을 찾을 수 없어요."));
            before = new State(organization.getSubscriptionStatus(), organization.getSubscriptionExpiresAt(),
                    organization.getSubscriptionSeats());
            after = apply(before, request, now, true);
            organization.setSubscriptionStatus(after.status());
            organization.setSubscriptionExpiresAt(after.expiresAt());
            organization.setSubscriptionSeats(after.seats());
            organization.setSubscriptionUpdatedAt(now);
            organizations.saveAndFlush(organization);
        }

        repository.insertLog(new SubscriptionAdminRepository.NewLog(kind, id, request.action().name(),
                request.action() == SubscriptionAction.TERMINATE ? null : request.days(),
                before.status().name(), before.expiresAt(), before.seats(),
                after.status().name(), after.expiresAt(), after.seats(), reason, manager.getId()));
        return repository.find(kind, id).map(row -> item(row, now))
                .orElseThrow(() -> notFound("바꾼 이용권을 다시 읽지 못했어요."));
    }

    record State(SubscriptionStatus status, Instant expiresAt, Integer seats) {}

    /** 바꾸기 전 상태와 요청으로 바꾼 뒤 상태를 정한다. 지금 이용 중인지는 만료 시각까지 따진 값으로 본다. */
    State apply(State before, Change request, Instant now, boolean organization) {
        if (!sameInstant(before.expiresAt(), request.expectedExpiresAt())) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED,
                    "다른 관리자나 결제가 먼저 이용권을 바꿨어요. 목록을 새로고침해 주세요.", 409);
        }
        boolean active = before.status().grantsAccessAt(before.expiresAt(), now);
        Integer seats = organization ? request.seats() : null;
        return switch (request.action()) {
            case GRANT -> {
                if (active) throw conflict("이미 이용 중이에요. 연장을 써 주세요.");
                yield new State(SubscriptionStatus.ACTIVE, now.plus(Duration.ofDays(request.days())), seats);
            }
            case EXTEND -> {
                if (!active) throw conflict("이용 중이 아니에요. 새로 주기를 써 주세요.");
                if (before.expiresAt() == null) throw conflict("기간 제한이 없는 이용권이라 연장할 수 없어요.");
                yield new State(SubscriptionStatus.ACTIVE, before.expiresAt().plus(Duration.ofDays(request.days())),
                        organization && seats != null ? seats : before.seats());
            }
            case TERMINATE -> {
                if (!active) throw conflict("이미 이용 중이 아니에요.");
                yield new State(SubscriptionStatus.EXPIRED, now, before.seats());
            }
        };
    }

    private static String validate(Change request) {
        if (request == null || request.action() == null) throw invalid("할 일을 골라 주세요.");
        String reason = request.reason() == null ? "" : request.reason().trim();
        if (reason.isEmpty()) throw invalid("바꾸는 사유를 적어 주세요.");
        if (reason.length() > MAX_REASON) throw invalid("사유는 " + MAX_REASON + "자까지 쓸 수 있어요.");
        if (request.action() == SubscriptionAction.TERMINATE) {
            if (request.days() != null || request.seats() != null) throw invalid("끝내기에는 기간과 인원을 쓰지 않아요.");
        } else if (request.days() == null || request.days() < 1 || request.days() > MAX_DAYS) {
            throw invalid("기간은 1일부터 " + MAX_DAYS + "일까지 정할 수 있어요.");
        }
        if (request.seats() != null && (request.seats() < 1 || request.seats() > MAX_SEATS)) {
            throw invalid("인원은 1명부터 " + MAX_SEATS + "명까지 정할 수 있어요.");
        }
        return reason;
    }

    private static Item item(SubscriptionAdminRepository.Row row, Instant now) {
        SubscriptionStatus stored = SubscriptionStatus.valueOf(row.storedStatus());
        return new Item(row.kind(), row.id(), row.name(), row.detail(), stored.effectiveAt(row.expiresAt(), now),
                stored.grantsAccessAt(row.expiresAt(), now), row.expiresAt(), row.seats(), row.updatedAt(),
                row.qaTestAccount());
    }

    private static <T> Page<T> page(List<T> rows) {
        boolean hasNext = rows.size() > SubscriptionAdminRepository.PAGE_SIZE;
        return new Page<>(hasNext ? rows.subList(0, SubscriptionAdminRepository.PAGE_SIZE) : rows, hasNext);
    }

    /** DB는 마이크로초까지만 저장하므로 그 단위로 비교한다. */
    private static boolean sameInstant(Instant a, Instant b) {
        if (a == null || b == null) return a == b;
        return Objects.equals(a.truncatedTo(ChronoUnit.MICROS), b.truncatedTo(ChronoUnit.MICROS));
    }

    private static ApiException invalid(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message);
    }

    private static ApiException conflict(String message) {
        return ApiException.contractError(ErrorCode.VALIDATION_FAILED, message, 409);
    }

    private static ApiException notFound(String message) {
        return ApiException.contractError(ErrorCode.NOT_FOUND, message, 404);
    }
}
