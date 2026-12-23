package com.qstory.backend.identity.dto;

import com.qstory.backend.identity.entity.AppUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record UserSummary(
        UUID id,
        String role,
        String loginId,
        String email,
        String displayName,
        UUID organizationId,
        String subscriptionStatus,
        boolean grantsAccess,
        String childName,
        String profileImageUrl,
        Instant subscriptionExpiresAt,
        /**
         * 아직 받지 않은 필수 동의(GUARDIAN, OVERSEAS_TRANSFER, ORG_GUARDIAN_ACK) - 비어 있지 않으면 프런트가 다시 동의 화면을
         * 먼저 띄운다(약관 2026-10-v2 이전 가입자). ConsentService.pendingConsents.
         */
        List<String> pendingConsents,
        /**
         * 지금 전체 무료 개방 중인가(BETA_OPEN_ACCESS_ALL). true면 프런트가 가격·결제 버튼·이용권 구매 안내를 숨기고 무료 안내를
         * 보인다. 구독 상태(subscriptionStatus)와는 별개다.
         */
        boolean freeAccess,
        /**
         * 가입한 시각. 처리방침 변경 안내처럼 그 전에 가입한 회원에게만 보일 것을 프런트가 가린다(QA 12-23).
         * 기기 저장값만 보면 새 브라우저에서 이미 새 방침에 동의한 회원에게도 안내가 다시 떴다.
         */
        Instant joinedAt) {

    /** grantsAccess는 개인·기관 구독을 합친 값이라 호출자가 계산해 넘긴다(UserSummaryFactory). */
    public static UserSummary of(AppUser user, boolean grantsAccess, List<String> pendingConsents, boolean freeAccess) {
        return new UserSummary(
                user.getId(), user.getRole().name(), user.getLoginId(), user.getEmail(), user.getDisplayName(),
                user.getOrganization() == null ? null : user.getOrganization().getId(),
                user.getSubscriptionStatus().effectiveAt(user.getSubscriptionExpiresAt(), Instant.now()).name(),
                grantsAccess,
                user.getChildName(),
                user.getProfileImageUrl(),
                user.getSubscriptionExpiresAt(),
                pendingConsents == null ? List.of() : pendingConsents,
                freeAccess,
                user.getCreatedAt());
    }
}
