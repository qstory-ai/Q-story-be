package com.qstory.backend.entitlement.service;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.config.BetaProperties;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.org.entity.Organization;
import com.qstory.backend.org.repository.OrganizationRepository;
import com.qstory.backend.org.tutor.repository.OrganizationTutorRepository;
import com.qstory.backend.story.StoryManifest;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.repository.ParentClassSeat;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import com.qstory.backend.winterorder.WinterAdventureService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 의존 방향은 story -> entitlement -> {org, app_user, story_completion} 이며 절대 반대 방향이 아니다 - story
 * 패키지는 Organization/AppUser의 형태를 알 필요가 없고, 오직 "이 호출자가 허용되는가"만 알면
 * 된다. 현재 "HG"는 requiresEntitlement=false이므로, 모든 호출자(익명 포함)가 callerOrNull에
 * 손대기도 전에 단축 실행(short-circuit)된다; 무료 데모가 무조건 동작하는 것은 이 덕분이며,
 * 여기 특별한 케이스 처리가 있어서가 아니다.
 *
 * <p>접근권은 기관 구독과 개인 구독의 OR이다. 기관 구독이 적용되는 사람은 셋이다:
 * 원장(자기 기관), 선생님(소속 기관 중 하나라도 구독이 유효하면), 학부모(아이가 들어간 기관 반의 기관
 * 구독이 유효하고 아이가 결제한 인원 안에 들 때). 학부모의 근거는 계정 소속이 아니라 학생 명단이고, 결제
 * 인원(subscription_seats)은 학부모가 연결된 학생 중 먼저 등록된 학생부터 채운다 - 인원 기록이 없는 예전 구독은 제한이
 * 없다. 모든 값을 JWT 클레임이 아니라 매 호출마다 DB에서 새로 읽는다 - 구독 상태와 명단은 토큰 발급
 * 이후에도 바뀔 수 있어서다. 보호자는 열람 가능한 수업 기록의 동화를 가정에서 무료로 이용할 수 있다.
 * 이 작품별 체험권은 전체 이용권(hasAccess)에 포함하지 않으며, 기존 수업 리포트의 연결/이력 규칙을 따른다.
 *
 * <p>전체 무료 개방(qstory.beta.open-access-all)이 켜져 있으면 위 규칙보다 먼저 로그인한 모든 호출자를 통과시킨다. 구독 데이터는
 * 읽지도 바꾸지도 않으므로 스위치를 끄면 위 규칙이 그대로 다시 적용된다. 비로그인 호출자는 여전히 402다.
 *
 * <p>공개일(StoryManifest.opensAt)은 이용권보다 먼저 본다. 그 시각 전에는 이용권이 있어도, 전체 무료 개방 중이어도
 * 403 STORY_NOT_YET_OPEN이다. 미리 확인해야 하는 운영 계정(STAFF)과 승인된 QA 계정만 예외다.
 *
 * <p>그림책 모험대 이야기(qstory.winter-adventure.story-ids)는 모험대 이용권이 열린 보호자에게 가정별 일정으로 열린다.
 * 그 보호자에게는 공통 공개일과 이용권 검사 대신 "그 주차 1일 차가 됐는가"만 본다(WinterAdventureService).
 * 이용권이 없거나 끝난 계정은 위의 원래 규칙을 그대로 따른다.
 */
@Service
public class EntitlementService {

    private final OrganizationRepository organizationRepository;
    private final AppUserRepository appUserRepository;
    private final TutorStudentRepository tutorStudentRepository;
    private final OrganizationTutorRepository organizationTutorRepository;
    private final BetaProperties beta;
    private final StoryCompletionRepository completions;
    private final Clock clock;

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    /** 모험대 일정. 테스트처럼 빈이 없으면 모험대 규칙 없이 원래대로 판단한다. */
    private WinterAdventureService adventure;

    @Autowired(required = false)
    void setAdventure(WinterAdventureService adventure) {
        this.adventure = adventure;
    }

    // 앱에는 Clock 빈이 없다. 테스트만 시계를 넣는다(AcquisitionService와 같은 모양).
    @Autowired
    public EntitlementService(
            OrganizationRepository organizationRepository, AppUserRepository appUserRepository,
            TutorStudentRepository tutorStudentRepository, OrganizationTutorRepository organizationTutorRepository,
            BetaProperties beta, StoryCompletionRepository completions) {
        this(organizationRepository, appUserRepository, tutorStudentRepository, organizationTutorRepository,
                beta, completions, Clock.systemUTC());
    }

    EntitlementService(
            OrganizationRepository organizationRepository, AppUserRepository appUserRepository,
            TutorStudentRepository tutorStudentRepository, OrganizationTutorRepository organizationTutorRepository,
            BetaProperties beta, StoryCompletionRepository completions, Clock clock) {
        this.clock = clock;
        this.organizationRepository = organizationRepository;
        this.appUserRepository = appUserRepository;
        this.tutorStudentRepository = tutorStudentRepository;
        this.organizationTutorRepository = organizationTutorRepository;
        this.beta = beta;
        this.completions = completions;
    }

    public void assertAccessible(StoryManifest story, CurrentUser callerOrNull) {
        if (adventureAllows(story, callerOrNull)) return;
        if (adventureLocked(story.storyId(), callerOrNull)) {
            throw ApiException.contractError(ErrorCode.ENTITLEMENT_REQUIRED, "그림책 모험대 이용권이 있어야 열려요.", 402);
        }
        assertOpened(story, callerOrNull);
        // 운영 계정은 이용권 없이도 잠긴 이야기를 연다. staff 장면표가 같은 내용 API를 쓴다.
        if (!story.requiresEntitlement() || (callerOrNull != null && callerOrNull.role() == Role.STAFF)) {
            return;
        }
        if (callerOrNull == null || !(freeAccess() || betaOpen(callerOrNull.role()) || orgGrantsAccess(callerOrNull)
                || personalGrantsAccess(callerOrNull) || homeExperienceStoryIds(callerOrNull).contains(story.storyId()))) {
            throw ApiException.contractError(ErrorCode.ENTITLEMENT_REQUIRED, "이 이야기는 이용권이 있어야 열려요.", 402);
        }
    }

    /**
     * 모험대 이용권이 열린 보호자가 모험대 이야기를 여는가. 그 주차 1일 차 전이면 403, 됐으면 true다.
     * 이용권이 없으면 false를 돌려 원래 규칙으로 넘긴다.
     */
    private boolean adventureAllows(StoryManifest story, CurrentUser callerOrNull) {
        if (adventure == null || callerOrNull == null || callerOrNull.role() != Role.PARENT
                || !adventure.isAdventureStory(story.storyId())) {
            return false;
        }
        LocalDate opensOn = adventure.storyOpens(callerOrNull.userId()).get(story.storyId());
        if (opensOn == null) return false;
        if (adventure.today().isBefore(opensOn) && !canPreview(callerOrNull)) {
            throw ApiException.contractError(ErrorCode.STORY_NOT_YET_OPEN,
                    opensOn.getMonthValue() + "월 " + opensOn.getDayOfMonth() + "일에 열려요.", 403);
        }
        return true;
    }

    /**
     * 모험대 이야기인데 이 계정에 열린 이용권이 없는가. 전체 무료 개방, 구독, 기관, 수업 체험권으로는 열지 않는다.
     * 무료 이야기는 원래 규칙대로 열리고 모험대 회차만 이용권 구매자에게 열린다. 운영 계정과 승인된 QA 계정은 미리 본다.
     * 이용권이 있으면 adventureAllows가 먼저 판단하므로 여기서는 이용권이 없는 경우만 남는다.
     */
    public boolean adventureLocked(String storyId, CurrentUser callerOrNull) {
        if (adventure == null || !adventure.isAdventureStory(storyId)) return false;
        if (callerOrNull != null && callerOrNull.role() == Role.PARENT
                && adventure.storyOpens(callerOrNull.userId()).containsKey(storyId)) {
            return false;
        }
        return !canPreview(callerOrNull);
    }

    /**
     * 서재가 보여 줄 모험대 이야기별 공개일. 이용권이 열린 보호자만 값이 있다. 키는 storyId, 값은 그 가정에서 열리는 날이다.
     */
    public Map<String, LocalDate> adventureOpens(CurrentUser callerOrNull) {
        if (adventure == null || callerOrNull == null || callerOrNull.role() != Role.PARENT) return Map.of();
        return adventure.storyOpens(callerOrNull.userId());
    }

    /** 가정별 공개일을 서재 opensAt 모양(그날 0시 KST)으로 바꾼다. 이미 열렸으면 null이다. */
    public Instant adventureOpensAt(LocalDate opensOn) {
        LocalDate today = adventure == null ? LocalDate.now(KST) : adventure.today();
        return today.isBefore(opensOn) ? opensOn.atStartOfDay(KST).toInstant() : null;
    }

    /** 공개일 전이면 막는다. 운영 계정과 승인된 QA 계정은 미리 볼 수 있다. */
    private void assertOpened(StoryManifest story, CurrentUser callerOrNull) {
        Instant opensAt = story.opensAt();
        if (opensAt == null || !clock.instant().isBefore(opensAt) || canPreview(callerOrNull)) {
            return;
        }
        ZonedDateTime day = opensAt.atZone(KST);
        throw ApiException.contractError(ErrorCode.STORY_NOT_YET_OPEN,
                day.getMonthValue() + "월 " + day.getDayOfMonth() + "일에 열려요.", 403);
    }

    private boolean canPreview(CurrentUser callerOrNull) {
        if (callerOrNull == null) return false;
        if (callerOrNull.role() == Role.STAFF) return true;
        return appUserRepository.findById(callerOrNull.userId())
                .filter(user -> user.getDeletedAt() == null)
                .map(user -> user.getQaAccessStatus() == com.qstory.backend.identity.QaAccessStatus.APPROVED)
                .orElse(false);
    }

    /** 수업 기록으로 열리는 동화만. 전체 이용권(hasAccess)에는 합치지 않는다. */
    public Set<String> homeExperienceStoryIds(CurrentUser callerOrNull) {
        if (callerOrNull == null || callerOrNull.role() != Role.PARENT) return Set.of();
        return appUserRepository.findById(callerOrNull.userId())
                .filter(user -> user.getDeletedAt() == null && user.getRole() == Role.PARENT)
                .map(user -> Set.copyOf(completions.findHomeExperienceStoryIds(callerOrNull.userId())))
                .orElseGet(Set::of);
    }

    /** 화면이 잠금을 판단하는 "지금 전체 이야기를 이용할 수 있는가" - 개인 구독과 기관 구독을 합친 값이다. */
    public boolean hasAccess(AppUser user) {
        if (user.getQaAccessStatus() == com.qstory.backend.identity.QaAccessStatus.APPROVED) return true;
        if (freeAccess() || betaOpen(user.getRole())) {
            return true;
        }
        boolean personal = user.getSubscriptionStatus().grantsAccessAt(user.getSubscriptionExpiresAt(), Instant.now());
        return personal || orgGrantsAccess(new CurrentUser(
                user.getId(), user.getRole(), user.getOrganization() == null ? null : user.getOrganization().getId()));
    }

    /**
     * 지금 전체 무료 개방 중인가(qstory.beta.open-access-all). 켜져 있으면 로그인한 모든 역할이 결제 없이 이용한다.
     * 화면은 UserSummary.freeAccess로 이 값을 받아 가격·결제 안내를 숨긴다.
     */
    public boolean freeAccess() {
        return beta.openAccessAll();
    }

    /** 베타 기간 선생님·관리자 전체 개방 - 보호자는 해당하지 않는다. */
    private boolean betaOpen(Role role) {
        return beta.openAccessTutorOrg() && (role == Role.TUTOR || role == Role.DIRECTOR);
    }

    private boolean orgGrantsAccess(CurrentUser caller) {
        return switch (caller.role()) {
            case DIRECTOR -> caller.orgId() != null
                    && organizationRepository.findById(caller.orgId()).filter(this::grantsAccess).isPresent();
            case TUTOR -> organizationTutorRepository.findOrganizationsOfTutor(caller.userId()).stream()
                    .anyMatch(this::grantsAccess);
            case PARENT -> tutorStudentRepository.findClassSeatsOfParent(caller.userId()).stream()
                    .anyMatch(seat -> grantsAccess(seat.organization()) && withinPaidSeats(seat));
            default -> false;
        };
    }

    /** 결제한 인원 안에 드는가 - 학부모가 연결된 학생 중 먼저 등록된 학생부터 채운다. 인원 기록이 없으면 제한이 없다. */
    private boolean withinPaidSeats(ParentClassSeat seat) {
        Integer seats = seat.organization().getSubscriptionSeats();
        if (seats == null) {
            return true;
        }
        return tutorStudentRepository.countEarlierInOrganization(
                seat.organization().getId(), seat.linkedAt(), seat.studentId()) < seats;
    }

    private boolean grantsAccess(Organization organization) {
        return organization.getSubscriptionStatus().grantsAccessAt(organization.getSubscriptionExpiresAt(), Instant.now());
    }

    private boolean personalGrantsAccess(CurrentUser caller) {
        AppUser user = appUserRepository.findById(caller.userId()).orElse(null);
        return user != null && user.getDeletedAt() == null && (user.getQaAccessStatus() == com.qstory.backend.identity.QaAccessStatus.APPROVED
                || user.getSubscriptionStatus().grantsAccessAt(user.getSubscriptionExpiresAt(), Instant.now()));
    }
}
