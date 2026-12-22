package com.qstory.backend.completionsurvey.service;

import com.qstory.backend.betaevents.TrafficType;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.completionsurvey.dto.CompletionSurveyFormResponse;
import com.qstory.backend.completionsurvey.dto.CompletionSurveySubmission;
import com.qstory.backend.completionsurvey.entity.CompletionSurvey;
import com.qstory.backend.completionsurvey.entity.CompletionSurveyForm;
import com.qstory.backend.completionsurvey.repository.CompletionSurveyFormRepository;
import com.qstory.backend.completionsurvey.repository.CompletionSurveyRepository;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 완주 후 부모 리포트 화면에서 남기는 "1분 체험 후기". LaunchNotificationService와 같은 이유로
 * (익명 제출, 인증 세션 없음) 클라이언트 검증을 다시 믿지 않고 여기서 재확인한다.
 *
 * <p>닫힌 선택지(단일 선택이고 "기타" 자유 입력이 없는 문항)만 허용 목록으로 엄격히 검증한다 -
 * "기타"가 있는 문항(bestAspect)과 체크박스 문항(childReactions/disruptions)은 프론트 UI 문구가
 * 나중에 바뀌어도 배포 없이 값을 받을 수 있도록 비어있지 않은지/길이만 확인한다.
 *
 * <p>문항 글과 선택지는 completion_survey_form(db/schema/111)에 버전별로 있다. 화면이 보낸 formVersion의
 * 선택지로 닫힌 문항을 검사한다. 버전이 없거나(예전 앱) 그 버전을 못 읽으면 아래 코드의 선택지(1번 버전과 같다)로 검사한다.
 */
@Service
public class CompletionSurveyService {
    /** 체험 화면에서 낸 후기를 체험 번호에 잇는다(170). 테스트처럼 체험 서비스가 없으면 잇지 않는다. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.qstory.backend.trial.TrialSessionService trials;

    private static final Set<String> CHILD_AGE_BANDS =
            Set.of("5세 이하", "6세", "7세", "8세", "9세", "10세 이상");
    private static final Set<String> INPUT_UNDERSTANDING_OPTIONS = Set.of(
            "아이가 먼저 “내가 말해서 바뀌었어”라고 표현했어요",
            "말로 표현하지는 않았지만 달라진 장면에 반응했어요",
            "부모가 설명해 주자 이해했어요",
            "알아차리지 못한 것 같아요",
            "잘 모르겠어요");
    private static final Set<String> HELP_NEEDED_OPTIONS = Set.of(
            "거의 혼자 듣고 답했어요",
            "가끔 질문을 다시 설명해 줬어요",
            "여러 번 부모가 답변을 도와줬어요",
            "아이가 직접 답하기 어려워했어요");
    private static final Set<String> RETRY_INTEREST_OPTIONS = Set.of(
            "나오면 꼭 다시 체험하고 싶어요",
            "아마 다시 체험할 것 같아요",
            "아직 잘 모르겠어요",
            "아마 다시 체험하지 않을 것 같아요",
            "다시 체험할 생각이 없어요");
    private static final Set<String> REVIEW_USAGE_CONSENT_OPTIONS = Set.of(
            "아이 나이대와 함께 익명으로 공개해도 괜찮아요",
            "Q-Story 내부 개선에만 사용해 주세요",
            "한 줄 후기를 작성하지 않았어요");
    /** 후기 첫 문항 "오늘 누가 체험했나요?"의 값. 화면 글과 따로 두어 문구가 바뀌어도 통계 값은 그대로다. */
    private static final Set<String> EXPERIENCED_BY = Set.of("CHILD", "GUARDIAN_ONLY");
    /** 웹사이트 개편 시안(FB-02)의 객관식 5문항 양식. 화면 글이 곧 저장 값이라 문구를 바꾸면 여기도 같이 바꾼다. */
    public static final String SHORT_V1 = "SHORT_V1";
    /**
     * 시안 후기02(12-14): 3세 이하 / 4세~9세 / 10세 이상. 화면은 이 여덟 값을 보낸다.
     * "4세 이하"는 12-12부터 12-14 전까지 화면이 보낸 값이다. 이미 저장된 답과 예전 앱 때문에 계속 받는다.
     */
    private static final Set<String> SHORT_AGE_BANDS =
            Set.of("4세 이하", "3세 이하", "4세", "5세", "6세", "7세", "8세", "9세", "10세 이상");
    private static final Set<String> SHORT_ENJOYMENT_OPTIONS = Set.of(
            "매우 즐거워했어요",
            "즐거워했어요",
            "보통이에요",
            "별로 즐거워하지 않았어요",
            "전혀 즐거워하지 않았어요",
            "관찰하지 못했어요");
    private static final Set<String> SHORT_HELP_NEEDED_OPTIONS = Set.of(
            "혼자서 이용했어요",
            "시작할 때만 도와줬어요",
            "중간에 한두 번 도와줬어요",
            "여러 번 도와줘야 했어요",
            "대부분 함께 진행했어요",
            "관찰하지 못했어요");
    /** 한 줄 후기(6번)를 남겼을 때 7번 "한 줄 후기를 어떻게 써도 될까요?"의 답. */
    private static final Set<String> SHORT_REVIEW_USAGE_OPTIONS = Set.of(
            "아이 나이대와 함께 익명으로 공개해도 괜찮아요",
            "Q-Story 내부 개선에만 사용해 주세요");
    private static final Set<String> WANTS_NEXT_STORIES_OPTIONS =
            Set.of("네, 안내받을 연락처를 남길게요", "이번에는 괜찮아요");
    private static final Set<String> CONTACT_CONSENT_OPTIONS =
            Set.of("동의합니다", "연락처를 남기지 않았습니다");

    /** 앱이 보낸 접속 구분을 대문자로 맞춘다. 모르는 값이나 빈 값은 공개 베타로 본다. */
    public static String trafficType(String value) {
        if (value == null) return TrafficType.BETA;
        String upper = value.trim().toUpperCase(java.util.Locale.ROOT);
        return TrafficType.VALUES.contains(upper) ? upper : TrafficType.BETA;
    }

    private static final int MIN_SCALE = 1;
    private static final int MAX_SCALE = 5;
    private static final int MAX_CHECKBOX_ITEMS = 20;
    private static final int MAX_CHECKBOX_ITEM_LENGTH = 200;

    private static final Logger log = LoggerFactory.getLogger(CompletionSurveyService.class);

    /** 선택지 글이 그대로 답 칼럼에 들어가므로 칼럼 길이를 넘는 선택지는 받지 않는다(db/schema/016). */
    private static final int AGE_BAND_LENGTH = 20;
    private static final int OPTION_LENGTH = 100;

    private final CompletionSurveyRepository repository;
    private final CompletionSurveyFormRepository forms;

    public CompletionSurveyService(CompletionSurveyRepository repository, CompletionSurveyFormRepository forms) {
        this.repository = repository;
        this.forms = forms;
    }

    /** 지금 쓰는 문항. 없거나 읽지 못하면 비어 있고, 화면은 코드의 문항을 쓴다. */
    @Transactional(readOnly = true)
    public Optional<CompletionSurveyFormResponse> currentForm() {
        try {
            return forms.findFirstByActiveTrue()
                    .map(form -> new CompletionSurveyFormResponse(form.getVersion(), form.getContent()));
        } catch (RuntimeException failure) {
            log.warn("completion-survey-form.read-failed reason={}", failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 새 클라이언트만 인터뷰 문항을 요청한다. 구버전 앱에는 기존 활성 양식을 유지한다. */
    @Transactional(readOnly = true)
    public Optional<CompletionSurveyFormResponse> interviewForm() {
        return findForm(2).map(form -> new CompletionSurveyFormResponse(form.getVersion(), form.getContent()));
    }

    @Transactional
    public void submit(CompletionSurveySubmission submission) {
        if (submission.surveySchema() != null) {
            requireOneOf(submission.surveySchema(), Set.of(SHORT_V1), "후기 양식을 알 수 없어요. 새로고침해 주세요.");
            submitShort(submission);
            return;
        }
        String storyId = requireText(submission.storyId(), 64, "storyId가 없어요.");
        Optional<CompletionSurveyForm> form = findForm(submission.formVersion());
        Map<String, Object> questions = form.map(found -> asMap(found.getContent().get("questions"))).orElse(Map.of());
        String childAgeBand = requireOneOf(
                submission.childAgeBand(), options(questions, "childAgeBand", CHILD_AGE_BANDS, AGE_BAND_LENGTH),
                "아이 나이를 선택해 주세요.");
        String experiencedBy = submission.experiencedBy() == null ? null : requireOneOf(
                submission.experiencedBy(), EXPERIENCED_BY, "오늘 누가 체험했는지 다시 선택해 주세요.");
        // 보호자만 둘러본 경우 화면은 아이 관찰 문항(몰입·이해·도움·반응·불편)을 묻지 않는다.
        // 그때만 빈 답을 받는다. 아이가 했거나 값이 없는 예전 앱은 지금처럼 모두 필수다.
        boolean guardianOnly = "GUARDIAN_ONLY".equals(experiencedBy);
        Integer childEngagement = guardianOnly && submission.childEngagement() == null ? null
                : requireScale(submission.childEngagement(), "아이의 몰입도를 선택해 주세요.");
        String inputUnderstanding = guardianOnly && blank(submission.inputUnderstanding()) ? null : requireOneOf(
                submission.inputUnderstanding(),
                options(questions, "inputUnderstanding", INPUT_UNDERSTANDING_OPTIONS, OPTION_LENGTH),
                "아이의 반응을 선택해 주세요.");
        String helpNeeded = guardianOnly && blank(submission.helpNeeded()) ? null
                : requireOneOf(submission.helpNeeded(), options(questions, "helpNeeded", HELP_NEEDED_OPTIONS, OPTION_LENGTH),
                        "도움 정도를 선택해 주세요.");
        List<String> childReactions = guardianOnly && empty(submission.childReactions()) ? null
                : requireChecklist(submission.childReactions(), "아이가 보인 반응을 선택해 주세요.");
        List<String> disruptions = guardianOnly && empty(submission.disruptions()) ? null
                : requireChecklist(submission.disruptions(), "불편했던 점을 선택해 주세요.");
        int reportHelpfulness =
                requireScale(submission.reportHelpfulness(), "부모 리포트 도움 정도를 선택해 주세요.");
        String bestAspect = requireText(submission.bestAspect(), 200, "가장 좋았던 점을 선택해 주세요.");
        String topPriority = optionalText(submission.topPriority(), 500);
        String retryInterest = requireOneOf(
                submission.retryInterest(), options(questions, "retryInterest", RETRY_INTEREST_OPTIONS, OPTION_LENGTH),
                "다시 체험할 의향을 선택해 주세요.");
        String oneLineReview = optionalText(submission.oneLineReview(), 500);
        String reviewUsageConsent = requireOneOf(
                submission.reviewUsageConsent(),
                options(questions, "reviewUsageConsent", REVIEW_USAGE_CONSENT_OPTIONS, OPTION_LENGTH),
                "후기 사용 동의 여부를 선택해 주세요.");
        boolean interviewForm = submission.interviewParticipation() != null;
        String participation = interviewForm ? requireOneOf(submission.interviewParticipation(),
                Set.of("YES", "NO", "SKIPPED"), "인터뷰 참여 여부를 다시 선택해 주세요.") : null;
        boolean optedIn = "YES".equals(participation);
        String phone = optedIn ? requirePhone(submission.interviewPhone()) : null;
        if (optedIn && !Boolean.TRUE.equals(submission.interviewContactConsent())) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED,
                    "전화 인터뷰를 신청하려면 휴대전화 번호 수집·이용 및 연락에 동의해 주세요.");
        }
        // 구버전 앱의 체험단 답변은 기존 칸에 보존한다. 새 인터뷰 목적과 섞거나 동의로 간주하지 않는다.
        String wantsNextStories = interviewForm ? null : requireOneOf(
                submission.wantsNextStories(),
                options(questions, "wantsNextStories", WANTS_NEXT_STORIES_OPTIONS, OPTION_LENGTH),
                "다음 이야기 체험 의향을 선택해 주세요.");
        String contact = interviewForm ? null : optionalText(submission.contact(), 254);
        String contactConsent = interviewForm ? null : requireOneOf(
                submission.contactConsent(), options(questions, "contactConsent", CONTACT_CONSENT_OPTIONS, OPTION_LENGTH),
                "연락처 수집 동의 여부를 선택해 주세요.");

        var saved = repository.save(CompletionSurvey.builder()
                .storyId(storyId)
                .childAgeBand(childAgeBand)
                .childEngagement(childEngagement)
                .inputUnderstanding(inputUnderstanding)
                .helpNeeded(helpNeeded)
                .childReactions(childReactions)
                .disruptions(disruptions)
                .reportHelpfulness(reportHelpfulness)
                .bestAspect(bestAspect)
                .topPriority(topPriority)
                .retryInterest(retryInterest)
                .oneLineReview(oneLineReview)
                .reviewUsageConsent(reviewUsageConsent)
                .wantsNextStories(wantsNextStories)
                .contact(contact)
                .contactConsent(contactConsent)
                .interviewParticipation(participation)
                .interviewPhone(phone)
                .interviewContactConsent(interviewForm ? optedIn : null)
                .interviewConsentVersion(optedIn ? "PHONE_INTERVIEW_V1" : null)
                .formVersion(form.map(CompletionSurveyForm::getVersion).orElse(null))
                .trafficType(trafficType(submission.trafficType()))
                .experiencedBy(experiencedBy)
                .createdAt(Instant.now())
                .build());
        linkTrial(saved, submission);
    }

    /**
     * SHORT_V1. 첫 문항(아이와 함께 했는지, 혼자 둘러봤는지)에 따라 문항이 갈린다(12-22 시안 2921:2418).
     * - 공통 머리: 보호자 성함(guardian_name), 아이 연령(child_age_band). 예전 앱은 보내지 않을 수 있어 서버는 선택으로 둔다
     * - CHILD: 1 즐거움, 2 도움, 3 가장 가치 있던 경험(best_aspect), 4 불편(복수), 5 다음 이용(retry_interest)
     * - GUARDIAN_ONLY: 1 가장 관심 간 기능(best_aspect), 2 불편(복수), 3 아이와 이용해 볼 의향(retry_interest). 즐거움·도움은 비운다
     * - 공통 꼬리: 불편을 골랐을 때 개선 의견(top_priority, 선택), 한 문장 소개(one_line_review, 선택),
     *   소개 사용 동의(소개를 적었을 때만 필수, 번호 없음), 전화 인터뷰(YES/NO 필수)
     * 3·4·5번은 "기타"에 적은 글이 그대로 오므로 목록 검사 없이 글자 수만 본다.
     * 그래서 12-14 시안에서 이 문항 선택지 글이 바뀌어도 서버 검사는 그대로다. 예전 글로 저장된 답도 그대로 남는다.
     */
    private void submitShort(CompletionSurveySubmission submission) {
        String storyId = requireText(submission.storyId(), 64, "storyId가 없어요.");
        String experiencedBy = requireOneOf(submission.experiencedBy(), EXPERIENCED_BY, "오늘 누가 체험했는지 선택해 주세요.");
        boolean child = "CHILD".equals(experiencedBy);
        // 12-22부터 혼자 둘러본 보호자에게도 아이 연령을 묻는다. 그 전 앱은 보호자 갈래에서 나이를 보내지 않았다.
        String childAgeBand = blank(submission.childAgeBand()) ? null
                : requireOneOf(submission.childAgeBand(), SHORT_AGE_BANDS, "아이 연령을 다시 선택해 주세요.");
        String guardianName = optionalText(submission.guardianName(), 40);
        String childEnjoyment = child ? requireOneOf(submission.childEnjoyment(), SHORT_ENJOYMENT_OPTIONS,
                "아이가 얼마나 즐겁게 이용했는지 선택해 주세요.") : null;
        String helpNeeded = child ? requireOneOf(submission.helpNeeded(), SHORT_HELP_NEEDED_OPTIONS,
                "부모님의 도움이 얼마나 필요했는지 선택해 주세요.") : null;
        String bestAspect = requireText(submission.bestAspect(), 200,
                child ? "가장 가치 있게 느낀 경험을 선택해 주세요." : "가장 관심이 간 기능을 선택해 주세요.");
        List<String> disruptions = requireChecklist(submission.disruptions(), "불편했던 점을 선택해 주세요.");
        String retryInterest = requireText(submission.retryInterest(), 100,
                child ? "다음 이용에 대한 생각을 선택해 주세요." : "아이와 이용해 볼 의향을 선택해 주세요.");
        String improvement = optionalText(submission.topPriority(), 500);
        String review = optionalText(submission.oneLineReview(), 500);
        String reviewUsage = review == null ? null : requireOneOf(submission.reviewUsageConsent(), SHORT_REVIEW_USAGE_OPTIONS,
                "한 줄 후기를 어떻게 써도 될지 선택해 주세요.");
        String participation = requireOneOf(submission.interviewParticipation(), Set.of("YES", "NO"),
                "인터뷰 참여 여부를 선택해 주세요.");
        boolean optedIn = "YES".equals(participation);
        // 신청했을 때만 인터뷰 성함을 남긴다. 따로 안 보냈으면 공통 문항의 보호자 성함을 쓴다. 예전 앱은 둘 다 없을 수 있어 막지 않는다.
        String interviewName = optedIn ? Optional.ofNullable(optionalText(submission.interviewName(), 40)).orElse(guardianName) : null;
        String phone = optedIn ? requirePhone(submission.interviewPhone()) : null;
        if (optedIn && !Boolean.TRUE.equals(submission.interviewContactConsent())) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED,
                    "전화 인터뷰를 신청하려면 휴대전화 번호 수집·이용 및 연락에 동의해 주세요.");
        }
        var saved = repository.save(CompletionSurvey.builder()
                .storyId(storyId)
                .surveySchema(SHORT_V1)
                .experiencedBy(experiencedBy)
                .childAgeBand(childAgeBand)
                .childEnjoyment(childEnjoyment)
                .helpNeeded(helpNeeded)
                .bestAspect(bestAspect)
                .disruptions(disruptions)
                .topPriority(improvement)
                .retryInterest(retryInterest)
                .oneLineReview(review)
                .reviewUsageConsent(reviewUsage)
                .interviewParticipation(participation)
                .interviewPhone(phone)
                .interviewName(interviewName)
                .guardianName(guardianName)
                .interviewContactConsent(optedIn)
                .interviewConsentVersion(optedIn ? "PHONE_INTERVIEW_V1" : null)
                .trafficType(trafficType(submission.trafficType()))
                .createdAt(Instant.now())
                .build());
        linkTrial(saved, submission);
    }

    private void linkTrial(CompletionSurvey saved, CompletionSurveySubmission submission) {
        if (trials == null || submission.trialId() == null || saved == null) return;
        repository.flush();
        trials.linkSurvey(saved.getId(), submission.trialId(), submission.trialToken());
    }

    private String requirePhone(String value) {
        String raw = value == null ? "" : value.trim();
        if (raw.length() > 32 || !raw.matches("[0-9\\s-]+")) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "연락받으실 휴대전화 번호를 확인해 주세요.");
        }
        String phone = raw.replaceAll("[\\s-]", "");
        if (!phone.matches("010[0-9]{8}")) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "010으로 시작하는 휴대전화 번호 11자리를 입력해 주세요.");
        }
        return phone;
    }

    private Optional<CompletionSurveyForm> findForm(Integer version) {
        if (version == null) return Optional.empty();
        try {
            return forms.findById(version);
        } catch (RuntimeException failure) {
            log.warn("completion-survey-form.read-failed version={} reason={}", version, failure.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 그 버전 문항의 선택지. 비어 있거나 모양이 다르거나 칼럼보다 긴 선택지가 있으면 코드의 선택지를 쓴다. */
    static Set<String> options(Map<String, Object> questions, String field, Set<String> fallback, int maxLength) {
        if (!(asMap(questions.get(field)).get("options") instanceof List<?> list) || list.isEmpty()) return fallback;
        var result = new LinkedHashSet<String>();
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.trim().length() > maxLength) return fallback;
            result.add(text.trim());
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }

    private static boolean empty(List<String> values) { return values == null || values.isEmpty(); }

    private String requireOneOf(String value, Set<String> allowed, String safeDetail) {
        String trimmed = value == null ? "" : value.trim();
        if (!allowed.contains(trimmed)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, safeDetail);
        }
        return trimmed;
    }

    private int requireScale(Integer value, String safeDetail) {
        if (value == null || value < MIN_SCALE || value > MAX_SCALE) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, safeDetail);
        }
        return value;
    }

    private List<String> requireChecklist(List<String> values, String safeDetail) {
        if (values == null || values.isEmpty() || values.size() > MAX_CHECKBOX_ITEMS) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, safeDetail);
        }
        for (String value : values) {
            if (value == null || value.trim().isEmpty() || value.length() > MAX_CHECKBOX_ITEM_LENGTH) {
                throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, safeDetail);
            }
        }
        return values;
    }

    private String requireText(String value, int maxLength, String safeDetail) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty() || trimmed.length() > maxLength) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, safeDetail);
        }
        return trimmed;
    }

    /** topPriority/oneLineReview/contact는 모두 선택 입력이다 - 비어 있으면 null로 저장한다. */
    private String optionalText(String value, int maxLength) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > maxLength) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "입력한 내용이 너무 길어요.");
        }
        return trimmed;
    }
}
