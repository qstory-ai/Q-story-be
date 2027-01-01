package com.qstory.backend.parent.notification.service;

import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.service.ConsentService;
import com.qstory.backend.parent.notification.dto.NotificationSettingsResponse;
import com.qstory.backend.parent.notification.dto.UpdateNotificationSettingsRequest;
import com.qstory.backend.parent.notification.entity.NotificationSettings;
import com.qstory.backend.parent.notification.repository.NotificationSettingsRepository;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사용자별 알림 preference 조회/수정. 회원 가입 직후에는 아직 행이 없어 기본값으로 응답하고,
 * 첫 수정 시점에 upsert한다 - "가입 후 GET → 기본값 반환" 사이에 백그라운드로 미리 만들지
 * 않는 이유는 그 편이 스키마 변경(새 컬럼 추가)에 더 잘 견디기 때문이다.
 */
@Service
public class NotificationSettingsService {

    /** 마케팅 수신을 바꿀 수 있는 곳 - 마이페이지 알림 설정과 동화 완주 뒤 안내 카드. */
    static final Set<String> MARKETING_SOURCES = Set.of("MYPAGE", "STORY_END");

    private final NotificationSettingsRepository repository;
    private final AppUserRepository userRepository;
    private final ConsentService consentService;

    public NotificationSettingsService(
            NotificationSettingsRepository repository, AppUserRepository userRepository, ConsentService consentService) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.consentService = consentService;
    }

    @Transactional(readOnly = true)
    public NotificationSettingsResponse read(CurrentUser caller) {
        return repository.findById(caller.userId())
                .map(NotificationSettingsResponse::of)
                .orElseGet(NotificationSettingsResponse::defaults);
    }

    /**
     * 홍보 메일 맨 아래 수신 거부 링크(MailOptOut.Purpose.MARKETING)에서 부른다. 로그인 없이 그 계정의 마케팅 수신을 끄고
     * 철회 이력(user_consent MARKETING, agreed=false, source=MAIL_LINK)을 한 줄 남긴다. 관리자 홍보 메일은 설정이 켜져 있어야
     * 보내므로(AdminMailRepository.MARKETING_ONLY) 다음 메일부터 빠진다. 없거나 탈퇴한 계정이면 false다.
     */
    @Transactional
    public boolean turnOffMarketingFromLink(UUID userId) {
        AppUser user = userRepository.findById(userId).filter(u -> u.getDeletedAt() == null).orElse(null);
        if (user == null) return false;
        NotificationSettings settings = repository.findById(userId).orElse(null);
        if (settings == null) return true; // 행이 없으면 기본값(꺼짐)이라 이미 받지 않는다.
        if (settings.isMarketingEnabled()) {
            settings.setMarketingEnabled(false);
            settings.setUpdatedAt(Instant.now());
            repository.save(settings);
            consentService.recordMarketingChange(userId, false, MAIL_LINK_SOURCE);
        }
        return true;
    }

    /** 메일 수신 거부 링크로 끈 기록의 출처. */
    static final String MAIL_LINK_SOURCE = "MAIL_LINK";

    /**
     * 마케팅 수신 값이 바뀌면 동의 이력(user_consent MARKETING)도 한 줄 남긴다. 관리자 홍보 메일은 설정과 동의 기록이
     * 둘 다 있어야 보내므로(AdminMailRepository), 가입 뒤에 켠 사람도 이 기록으로 대상이 된다.
     */
    @Transactional
    public NotificationSettingsResponse update(CurrentUser caller, UpdateNotificationSettingsRequest request) {
        String marketingSource = request.marketingSource() == null ? "MYPAGE" : request.marketingSource();
        if (!MARKETING_SOURCES.contains(marketingSource)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "알림 설정을 바꾼 곳이 올바르지 않아요.");
        }
        NotificationSettings settings = repository.findById(caller.userId())
                .orElseGet(() -> {
                    // 첫 수정 - user 프록시를 붙이고 기본값으로 새 행을 만든다. @MapsId가 user.id를
                    // 그대로 이 엔티티의 PK로 채운다.
                    AppUser user = userRepository.getReferenceById(caller.userId());
                    return NotificationSettings.builder()
                            .user(user)
                            .marketingEnabled(false)
                            .lessonReminderEnabled(true)
                            .lessonReportEnabled(true)
                            .adventureOpenEnabled(true)
                            .adventureReportEnabled(true)
                            .updatedAt(Instant.now())
                            .build();
                });
        if (request.marketingEnabled() != null && request.marketingEnabled() != settings.isMarketingEnabled()) {
            settings.setMarketingEnabled(request.marketingEnabled());
            consentService.recordMarketingChange(caller.userId(), request.marketingEnabled(), marketingSource);
        }
        if (request.lessonReminderEnabled() != null) settings.setLessonReminderEnabled(request.lessonReminderEnabled());
        if (request.lessonReportEnabled() != null) settings.setLessonReportEnabled(request.lessonReportEnabled());
        if (request.adventureOpenEnabled() != null) settings.setAdventureOpenEnabled(request.adventureOpenEnabled());
        if (request.adventureReportEnabled() != null) settings.setAdventureReportEnabled(request.adventureReportEnabled());
        settings.setUpdatedAt(Instant.now());
        return NotificationSettingsResponse.of(repository.save(settings));
    }
}
