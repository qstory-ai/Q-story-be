package com.qstory.backend.identity.service;

import com.qstory.backend.bookmark.repository.BookmarkRepository;
import com.qstory.backend.childstory.repository.ChildReadingProgressRepository;
import com.qstory.backend.childstory.repository.ChildStoryActivityRepository;
import com.qstory.backend.common.storage.SupabaseStorageClient;
import com.qstory.backend.config.AppProperties;
import com.qstory.backend.conversationrecord.repository.ConversationRecordRepository;
import com.qstory.backend.feedback.repository.ImprovementFeedbackRepository;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.repository.PasswordResetTokenRepository;
import com.qstory.backend.identity.security.TokenVersionCheck;
import com.qstory.backend.interaction.service.InteractionService;
import com.qstory.backend.notification.repository.NotificationRepository;
import com.qstory.backend.org.repository.ClassGroupRepository;
import com.qstory.backend.org.repository.ClassHomeroomHistoryRepository;
import com.qstory.backend.org.tutor.repository.OrganizationTutorRepository;
import com.qstory.backend.org.tutor.service.OrganizationTutorService;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.parent.notification.repository.NotificationSettingsRepository;
import com.qstory.backend.push.repository.PushDeviceTokenRepository;
import com.qstory.backend.recordingconsent.service.RecordingConsentService;
import com.qstory.backend.storyreport.repository.StoryCompletionRepository;
import com.qstory.backend.tutor.TutorStudentStatus;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.lesson.repository.LessonRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 회원 탈퇴의 실제 삭제와 익명화. 결제 기록(payment_order)과 탈퇴 사유·동의 이력(user_consent)이 이 계정
 * 행을 참조하므로 행은 지우지 않고 식별 정보를 비운다. 행이 남아 FK의 on delete cascade가 돌지 않으니
 * 딸린 데이터는 여기서 직접 지운다.
 *
 * <ul>
 *   <li>공통: 비밀번호 재설정 토큰, 북마크, 알림, 알림 설정, 앱 푸시 기기 토큰, 개선 의견, 이 계정의 대화 원장, 프로필 사진, 화면 녹화(이어진
 *   베타 세션 포함)·화면 녹화 동의, 화면 상호작용, 남은 기록이 가리키지 않는 회차와 대화 줄(play_session·play_turn), 통계 세션의
 *   계정 연결(story_sessions.user_id), 발급한 토큰(token_version을 올려 무효화).</li>
 *   <li>보호자가 아닌 계정: 음성 연구 계정 설정 행(보호자는 철회 기록으로 남는다).</li>
 *   <li>보호자: 가정 세션 기록 삭제, 지난 반 수업 열람 권한 해제(참여 명단은 유지), 반 명단 연결 해제, 아이 프로필 마스킹(가입 기록만 남김).</li>
 *   <li>선생님: 기관 반은 담임만 비우고(반·수업·학생·기록 유지), 기관 밖 자기 반·수업·학생·기록은 지운다.</li>
 *   <li>관리자: 기관과 기관 데이터는 그대로, 계정만 익명화.</li>
 * </ul>
 *
 * <p>보존: payment_order(5년), account_deletion_feedback, user_consent, 기관 반 수업 기록(과 그 회차 대화).
 *
 * <p>app_user를 가리키는 컬럼이 새로 생기면 AccountErasureCoverageTest가 실패한다 - 여기서 지우거나, 남기는 이유를 그
 * 테스트에 적는다.
 */
@Service
public class AccountErasureService {

    private static final Logger log = LoggerFactory.getLogger(AccountErasureService.class);

    static final String DELETED_DISPLAY_NAME = "탈퇴한 사용자";
    static final String MASKED_CHILD_NAME = "삭제됨";
    /** fe entities/child/model/avatars.ts CHILD_AVATARS[0].key - TutorStudentService의 기본값과 같다. */
    static final String DEFAULT_CHILD_AVATAR_KEY = "fox";

    /** 남은 기록이 가리키지 않는 이 계정의 회차(play_turn은 cascade로 함께 지워진다). */
    static final String DELETE_UNREFERENCED_PLAY_SESSIONS =
            "delete from play_session s where s.user_id = ? "
                    + "and not exists (select 1 from story_completion c where c.session_id = s.id)";
    /** 통계 세션(story_sessions)은 익명 통계로 남기고 계정 연결만 끊는다. */
    static final String DETACH_STORY_SESSIONS = "update story_sessions set user_id = null where user_id = ?";
    static final String DELETE_VOICE_RESEARCH_PREFERENCE = "delete from voice_research_preferences where user_id = ?";

    private static final String DELETE_JOIN_REQUESTS = "delete from public.organization_join_request where tutor_id = ?";
    static final String DELETE_CLASS_LINK_ATTEMPTS = "delete from public.class_link_attempt where parent_user_id = ?";
    static final String DELETE_CLASS_LINK_REQUESTS = "delete from public.class_link_request where parent_user_id = ?";
    static final String DELETE_LOGIN_LOG = "delete from public.auth_login_log where user_id = ?";
    static final String DELETE_MAIL_SEND_LOG = "delete from public.mail_send_log where user_id = ?";
    static final String DELETE_CREDENTIAL_ISSUE = "delete from public.credential_issue where user_id = ?";
    static final String DELETE_ACTIVITY_WORK = "delete from public.activity_work where user_id = ?";
    /** 활동 세션(db/schema/109). 턴은 on delete cascade로 함께 지워진다. 메일 기록은 activity_work와 함께 지워진다. */
    static final String DELETE_ACTIVITY_SESSION = "delete from public.activity_session where user_id = ?";
    static final String DELETE_TRIAL_SESSION = "delete from public.trial_session where user_id = ?";
    /** 가입 때 남긴 첫 유입 경로(176). */
    static final String DELETE_ACQUISITION = "delete from public.user_acquisition where user_id = ?";
    /** 겨울방학 사전신청(187). 신청 이메일이 들어 있다. 계정에 이어지지 않은 비회원 신청은 남는다. */
    static final String DELETE_WINTER_PREREG = "delete from public.winter_prereg where user_id = ?";
    static final String DELETE_WINTER_ADVENTURE_STEPS =
            "delete from winter_adventure_step where child_id in (select id from parent_child where parent_id = ?)";
    static final String DELETE_WINTER_ADVENTURE_DRAFTS =
            "delete from winter_adventure_draft where child_id in (select id from parent_child where parent_id = ?)";
    static final String DELETE_WINTER_ADVENTURE_REPORTS =
            "delete from winter_adventure_report where child_id in (select id from parent_child where parent_id = ?)";

    private final AppUserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final BookmarkRepository bookmarkRepository;
    private final ChildReadingProgressRepository readingProgressRepository;
    private final ChildStoryActivityRepository storyActivityRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationSettingsRepository notificationSettingsRepository;
    private final ImprovementFeedbackRepository improvementFeedbackRepository;
    private final ConversationRecordRepository conversationRecordRepository;
    private final StoryCompletionRepository storyCompletionRepository;
    private final ChildRepository childRepository;
    private final TutorStudentRepository tutorStudentRepository;
    private final LessonRepository lessonRepository;
    private final ClassGroupRepository classGroupRepository;
    private final ClassHomeroomHistoryRepository homeroomHistoryRepository;
    private final OrganizationTutorRepository organizationTutorRepository;
    private final OrganizationTutorService organizationTutorService;
    private final SupabaseStorageClient storageClient;
    private final StorageDeletionRetry storageDeletionRetry;
    private final AppProperties config;
    private final RecordingConsentService recordingConsentService;
    private final InteractionService interactionService;
    private final PushDeviceTokenRepository pushDeviceTokenRepository;
    private final JdbcTemplate jdbc;
    private final TokenVersionCheck tokenVersionCheck;

    public AccountErasureService(
            AppUserRepository userRepository, PasswordResetTokenRepository passwordResetTokenRepository,
            BookmarkRepository bookmarkRepository, NotificationRepository notificationRepository,
            NotificationSettingsRepository notificationSettingsRepository,
            ImprovementFeedbackRepository improvementFeedbackRepository,
            ConversationRecordRepository conversationRecordRepository,
            StoryCompletionRepository storyCompletionRepository, ChildRepository childRepository,
            TutorStudentRepository tutorStudentRepository, LessonRepository lessonRepository,
            ClassGroupRepository classGroupRepository, ClassHomeroomHistoryRepository homeroomHistoryRepository,
            OrganizationTutorRepository organizationTutorRepository,
            OrganizationTutorService organizationTutorService, SupabaseStorageClient storageClient,
            StorageDeletionRetry storageDeletionRetry, AppProperties config,
            RecordingConsentService recordingConsentService, InteractionService interactionService,
            PushDeviceTokenRepository pushDeviceTokenRepository, JdbcTemplate jdbc,
            TokenVersionCheck tokenVersionCheck, ChildReadingProgressRepository readingProgressRepository,
            ChildStoryActivityRepository storyActivityRepository) {
        this.readingProgressRepository = readingProgressRepository;
        this.storyActivityRepository = storyActivityRepository;
        this.jdbc = jdbc;
        this.tokenVersionCheck = tokenVersionCheck;
        this.userRepository = userRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.bookmarkRepository = bookmarkRepository;
        this.notificationRepository = notificationRepository;
        this.notificationSettingsRepository = notificationSettingsRepository;
        this.improvementFeedbackRepository = improvementFeedbackRepository;
        this.conversationRecordRepository = conversationRecordRepository;
        this.storyCompletionRepository = storyCompletionRepository;
        this.childRepository = childRepository;
        this.tutorStudentRepository = tutorStudentRepository;
        this.lessonRepository = lessonRepository;
        this.classGroupRepository = classGroupRepository;
        this.homeroomHistoryRepository = homeroomHistoryRepository;
        this.organizationTutorRepository = organizationTutorRepository;
        this.organizationTutorService = organizationTutorService;
        this.storageClient = storageClient;
        this.storageDeletionRetry = storageDeletionRetry;
        this.config = config;
        this.recordingConsentService = recordingConsentService;
        this.interactionService = interactionService;
        this.pushDeviceTokenRepository = pushDeviceTokenRepository;
    }

    /** 한 트랜잭션으로 지우고 익명화한다. 음성 연구 녹음 철회는 호출자(AuthService)가 먼저 별도 트랜잭션으로 한다. */
    @Transactional
    public void erase(AppUser user) {
        UUID userId = user.getId();
        Instant now = Instant.now();

        // 회차(play_session)로 이어진 베타 세션도 찾아 지우므로, 회차를 지우는 역할별 정리보다 먼저 한다.
        recordingConsentService.eraseForAccount(userId);
        interactionService.deleteAllByUserId(userId);

        if (user.getRole() == Role.PARENT) {
            eraseParentData(user, now);
        } else if (user.getRole() == Role.TUTOR) {
            eraseTutorData(userId);
        }
        if (user.getRole() != Role.PARENT) {
            // 보호자는 AuthService가 먼저 철회 기록으로 남긴다(VoiceResearchService.withdrawForDeletedAccount).
            jdbc.update(DELETE_VOICE_RESEARCH_PREFERENCE, userId);
        }
        // 회차와 대화 줄 - 위에서 기록을 지운 뒤에 한다. 남은 기록(기관 반 수업)이 가리키는 회차는 그 기록의 대화라 남긴다.
        jdbc.update(DELETE_UNREFERENCED_PLAY_SESSIONS, userId);
        jdbc.update(DETACH_STORY_SESSIONS, userId);

        passwordResetTokenRepository.deleteAllByUserId(userId);
        bookmarkRepository.deleteAllByUserId(userId);
        notificationRepository.deleteAllByUserId(userId);
        notificationSettingsRepository.deleteAllByUserId(userId);
        // 탈퇴한 계정의 기기로 푸시가 가지 않게 한다(075).
        pushDeviceTokenRepository.deleteAllByUserId(userId);
        // 선생님의 기관 소속 신청(083) - 대기·처리 기록 모두. 원장 화면에 탈퇴 계정의 신청이 남지 않게.
        jdbc.update(DELETE_JOIN_REQUESTS, userId);
        // 보호자의 반 연결 확인 기록(148)과 연결 요청(149) - 요청에 적은 아이 이름이 담임 화면에 남지 않게.
        jdbc.update(DELETE_CLASS_LINK_ATTEMPTS, userId);
        jdbc.update(DELETE_CLASS_LINK_REQUESTS, userId);
        // 로그인 기록(095).
        jdbc.update(DELETE_LOGIN_LOG, userId);
        // 메일 보낸 기록(207).
        jdbc.update(DELETE_MAIL_SEND_LOG, userId);
        improvementFeedbackRepository.deleteAllByUserId(userId);
        conversationRecordRepository.deleteAllByUserId(userId);
        jdbc.update("delete from qa_screen where user_id = ?", userId);
        // Shared QA review history stays with an anonymized actor; personal descriptions/transcripts are cleared.
        jdbc.update("update qa_issue set description = '탈퇴한 사용자의 제보', transcript = '[]'::jsonb where reporter_id = ?", userId);
        // AI가 만든 활동 결과(db/schema/107). 아이의 인터뷰 원문이 들어 있어 원장과 함께 지운다.
        // 받은 자격증(db/schema/110). 아이 이름이 카드에 들어 있다.
        jdbc.update(DELETE_CREDENTIAL_ISSUE, userId);
        jdbc.update(DELETE_ACTIVITY_WORK, userId);
        jdbc.update(DELETE_ACTIVITY_SESSION, userId);
        jdbc.update(DELETE_TRIAL_SESSION, userId);
        jdbc.update(DELETE_ACQUISITION, userId);
        jdbc.update(DELETE_WINTER_PREREG, userId);
        // 부모 비밀번호(db/schema/154) 해시도 지운다. 계정 행은 남지만 쓸 일이 없다.
        jdbc.update("update app_user set parent_pin_hash = null, parent_pin_failures = 0, parent_pin_locked_until = null where id = ?", userId);

        String profileObject = user.getProfileImageObjectName();
        user.setProfileImageObjectName(null);
        user.setProfileImageUrl(null);
        anonymize(user, now);
        // 이 계정에 발급한 토큰을 모두 무효로 한다(078) - deleted_at만으로도 막히지만 버전도 함께 올린다.
        user.setTokenVersion(user.getTokenVersion() + 1);
        tokenVersionCheck.evict(userId);
        userRepository.save(user);
        deleteProfileImageAfterCommit(userId, profileObject);
    }

    /**
     * 이번 배포 전에 탈퇴한 계정을 같은 방식으로 지우고 익명화한다(LegacyDeletedAccountCleanupService가 계정마다
     * 부른다). 탈퇴 시각은 원래 값을 남긴다. 탈퇴하지 않은 계정이면 아무것도 바꾸지 않고 예외를 던진다.
     */
    @Transactional
    public void eraseLegacyDeleted(UUID userId) {
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("account not found: " + userId));
        Instant originalDeletedAt = user.getDeletedAt();
        if (originalDeletedAt == null) {
            throw new IllegalStateException("account is not deleted: " + userId);
        }
        erase(user);
        user.setDeletedAt(originalDeletedAt);
        userRepository.save(user);
    }

    private void eraseParentData(AppUser parent, Instant now) {
        UUID parentId = parent.getId();
        jdbc.update("delete from tutor_student_photo where student_id in (select id from tutor_student where linked_parent_user_id = ?)", parentId);
        // 반 명단 연결 해제 - 그대로 두면 탈퇴 계정이 학생을 영구히 점유해 다른 보호자의 수락이 409로 막힌다.
        for (TutorStudent student : tutorStudentRepository.findByLinkedParentUser_Id(parentId)) {
            student.setLinkedParentUser(null);
            student.setLinkedAt(null);
            student.setChild(null);
            student.setStatus(TutorStudentStatus.PENDING_PARENT);
            tutorStudentRepository.save(student);
        }
        storyCompletionRepository.deleteHomeSessionsOf(parentId);
        storyCompletionRepository.clearParentAccessOf(parentId);
        // 105: 아이 행은 가려진 채 남아 FK cascade가 돌지 않는다. 읽기 진행과 활동 기록(아이가 말한 내용)은 직접 지운다.
        readingProgressRepository.deleteAllOfParent(parentId);
        storyActivityRepository.deleteAllOfParent(parentId);
        // 114: 아이 얼굴 사진은 가린 행에 남기지 않고 지운다.
        jdbc.update("delete from child_photo where child_id in (select id from parent_child where parent_id = ?)", parentId);
        // 196: 모험대 기록에도 아이가 한 말이 들어 있다.
        jdbc.update(DELETE_WINTER_ADVENTURE_STEPS, parentId);
        // 204: 하다 만 모험(이어 하기)도 아이 대답이 들어 있다.
        jdbc.update(DELETE_WINTER_ADVENTURE_DRAFTS, parentId);
        // 198: 주간 리포트 정리 글(관찰·부모 질문)도 아이 기록에서 나온 것이다. 아이 행이 남아 cascade가 돌지 않으니 직접 지운다.
        jdbc.update(DELETE_WINTER_ADVENTURE_REPORTS, parentId);
        childRepository.maskAllOfParent(parentId, MASKED_CHILD_NAME, DEFAULT_CHILD_AVATAR_KEY, now);
    }

    private void eraseTutorData(UUID tutorId) {
        jdbc.update("delete from tutor_student_photo where student_id in (select id from tutor_student where tutor_id = ?)", tutorId);
        jdbc.update("delete from tutor_story_activity where owner_id = ?", tutorId);
        // 기관 반: 학생은 반에 남기고 담임만 비운다(기관 명단·수업·기록은 기관 것).
        organizationTutorRepository.findByTutor_IdOrderByJoinedAtAsc(tutorId)
                .forEach(link -> organizationTutorService.detachTutor(link.getOrganization().getId(), tutorId));
        organizationTutorRepository.deleteByTutor_Id(tutorId);
        // 기관 밖 자기 반·수업·학생·기록. 자식 → 부모 순서로 지운다 - 학생은 반을 지우기 전에(반 id로 찾는다).
        storyCompletionRepository.deletePersonalSessionsOfTutor(tutorId);
        lessonRepository.deletePersonalLessonsOf(tutorId);
        tutorStudentRepository.deleteStudentsOfPersonalClasses(tutorId);
        tutorStudentRepository.deleteClassHistoryOfPersonalClasses(tutorId);
        homeroomHistoryRepository.deletePersonalHistoryOf(tutorId);
        classGroupRepository.deletePersonalClassesOf(tutorId);
    }

    /**
     * login_id(unique)와 (oauth_provider, oauth_subject)(부분 unique)를 원래 값 없이 바꿔 같은 아이디·이메일·
     * 소셜 계정으로 다시 가입할 수 있게 한다. id·role·created_at·organization은 결제·기관 기록 연결을 위해 남긴다.
     */
    private void anonymize(AppUser user, Instant now) {
        String token = UUID.randomUUID().toString();
        user.setLoginId("deleted:" + token);
        user.setEmail("deleted+" + token + "@deleted.invalid");
        user.setDisplayName(DELETED_DISPLAY_NAME);
        user.setPasswordHash(null);
        user.setOauthProvider(null);
        user.setOauthSubject(null);
        user.setChildName(null);
        user.setWorkPhone(null);
        user.setDeletedAt(now);
    }

    /**
     * 저장소 삭제는 되돌릴 수 없으니 커밋 뒤에 한다. 실패해도 컬럼은 이미 비어 있어 다시 노출되지 않지만, 파일은 지워야 하므로
     * 다시 시도 목록에 넣는다(StorageDeletionRetry가 한 시간마다 다시 지운다).
     */
    private void deleteProfileImageAfterCommit(UUID userId, String objectName) {
        if (objectName == null || !objectName.startsWith("profiles/" + userId + "/")) {
            return;
        }
        AppProperties.Supabase supabase = config.supabase();
        if (supabase == null || !supabase.configured() || supabase.profileImageBucket() == null
                || supabase.profileImageBucket().isBlank()) {
            log.warn("account-delete.profile-image-skipped userId={} reason=storage-not-configured", userId);
            return;
        }
        Runnable delete = () -> {
            if (!storageClient.delete(supabase.profileImageBucket(), objectName)) {
                log.warn("account-delete.profile-image-delete-failed userId={} object={} retry=queued", userId, objectName);
                storageDeletionRetry.enqueue(supabase.profileImageBucket(), objectName);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delete.run();
                }
            });
        } else {
            delete.run();
        }
    }
}
