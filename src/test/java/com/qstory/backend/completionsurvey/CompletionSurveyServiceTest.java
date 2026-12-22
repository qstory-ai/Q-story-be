package com.qstory.backend.completionsurvey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.completionsurvey.dto.CompletionSurveySubmission;
import com.qstory.backend.completionsurvey.entity.CompletionSurvey;
import com.qstory.backend.completionsurvey.entity.CompletionSurveyForm;
import com.qstory.backend.completionsurvey.repository.CompletionSurveyFormRepository;
import com.qstory.backend.completionsurvey.repository.CompletionSurveyRepository;
import com.qstory.backend.completionsurvey.service.CompletionSurveyService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CompletionSurveyServiceTest {

    private final CompletionSurveyRepository repository = mock(CompletionSurveyRepository.class);
    private final CompletionSurveyFormRepository forms = mock(CompletionSurveyFormRepository.class);
    private final CompletionSurveyService service = new CompletionSurveyService(repository, forms);

    private static CompletionSurveySubmission submission(String ageBand, Integer formVersion) {
        return new CompletionSurveySubmission("SLEEP", ageBand, 4, "잘 모르겠어요", "거의 혼자 듣고 답했어요",
                List.of("다음 장면을 예상했어요"), List.of("특별히 불편한 점은 없었어요"), 5, "아무거나", null,
                "아직 잘 모르겠어요", null, "한 줄 후기를 작성하지 않았어요", "이번에는 괜찮아요", null,
                "연락처를 남기지 않았습니다", formVersion, null, null, null, null, null, null, null, null, null, null, null);
    }

    private static CompletionSurveyForm form(int version, Map<String, Object> questions) {
        var form = new CompletionSurveyForm();
        form.setVersion(version);
        form.setActive(true);
        form.setContent(Map.of("questions", questions));
        return form;
    }

    private static CompletionSurveySubmission interview(String participation, String phone, Boolean consent) {
        var base = submission("7세", null);
        return new CompletionSurveySubmission(base.storyId(), base.childAgeBand(), base.childEngagement(),
                base.inputUnderstanding(), base.helpNeeded(), base.childReactions(), base.disruptions(),
                base.reportHelpfulness(), base.bestAspect(), base.topPriority(), base.retryInterest(),
                base.oneLineReview(), base.reviewUsageConsent(), null, null, null, null, participation, phone, consent, null, null, null, null, null, null, null, null);
    }

    @Test
    void phoneInterviewStoresItsOwnConsentAndNormalizedPhone() {
        service.submit(interview("YES", " 010-0000-0000 ", true));
        var answer = saved();
        assertEquals("YES", answer.getInterviewParticipation());
        assertEquals("01000000000", answer.getInterviewPhone());
        assertEquals(true, answer.getInterviewContactConsent());
        assertEquals("PHONE_INTERVIEW_V1", answer.getInterviewConsentVersion());
        assertNull(answer.getWantsNextStories());
        assertNull(answer.getContact());
        assertNull(answer.getContactConsent());
    }

    @Test
    void declinedInterviewDiscardsStalePhoneAndConsent() {
        service.submit(interview("NO", "010-0000-0000", true));
        assertEquals("NO", saved().getInterviewParticipation());
        assertNull(saved().getInterviewPhone());
        assertEquals(false, saved().getInterviewContactConsent());
        assertNull(saved().getInterviewConsentVersion());
    }

    @Test
    void optionalInterviewCanBeSkippedWithoutPhoneOrConsent() {
        service.submit(interview("SKIPPED", null, null));
        assertEquals("SKIPPED", saved().getInterviewParticipation());
        assertNull(saved().getInterviewPhone());
        assertEquals(false, saved().getInterviewContactConsent());
    }

    @Test
    void optInRequiresAnExplicitConsentAndValidPhone() {
        for (String phone : List.of("", "010-123-4567", "010-0000-0000abc", "parent@example.com", "02000000000")) {
            assertThrows(ApiException.class, () -> service.submit(interview("YES", phone, true)));
        }
        assertThrows(ApiException.class, () -> service.submit(interview("YES", null, true)));
        assertThrows(ApiException.class, () -> service.submit(interview("YES", "01000000000", false)));
        assertThrows(ApiException.class, () -> service.submit(interview("YES", "01000000000", null)));
        assertThrows(ApiException.class, () -> service.submit(interview("MAYBE", null, null)));
        verifyNoInteractions(repository);
    }

    @Test
    void legacyAnswersDoNotBecomeInterviewConsent() {
        service.submit(submission("7세", null));
        assertEquals("이번에는 괜찮아요", saved().getWantsNextStories());
        assertNull(saved().getInterviewParticipation());
        assertNull(saved().getInterviewContactConsent());
    }

    @Test
    void newAndOldAppsReceiveDifferentQuestionSets() {
        when(forms.findFirstByActiveTrue()).thenReturn(Optional.of(form(1, Map.of())));
        when(forms.findById(2)).thenReturn(Optional.of(form(2, Map.of())));
        assertEquals(1, service.currentForm().orElseThrow().version());
        assertEquals(2, service.interviewForm().orElseThrow().version());
    }

    @Test
    void newQuestionReadFailureAllowsBuiltInFallback() {
        when(forms.findById(2)).thenThrow(new IllegalStateException("db down"));
        assertTrue(service.interviewForm().isEmpty());
    }

    private CompletionSurvey saved() {
        ArgumentCaptor<CompletionSurvey> captor = ArgumentCaptor.forClass(CompletionSurvey.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void oldAppWithoutVersionUsesCodeOptions() {
        service.submit(submission("7세", null));
        assertEquals("7세", saved().getChildAgeBand());
        assertNull(saved().getFormVersion());
    }

    @Test
    void storedVersionOptionsDecideClosedAnswers() {
        when(forms.findById(2)).thenReturn(Optional.of(form(2, Map.of(
                "childAgeBand", Map.of("label", "나이", "options", List.of("만 4세", "만 5세"))))));

        service.submit(submission("만 5세", 2));
        assertEquals("만 5세", saved().getChildAgeBand());
        assertEquals(2, saved().getFormVersion());

        assertThrows(ApiException.class, () -> service.submit(submission("7세", 2)));
    }

    @Test
    void unknownVersionFallsBackToCodeOptions() {
        when(forms.findById(9)).thenReturn(Optional.empty());
        service.submit(submission("7세", 9));
        assertNull(saved().getFormVersion());
    }

    @Test
    void malformedOrTooLongOptionsFallBackToCode() {
        when(forms.findById(3)).thenReturn(Optional.of(form(3, Map.of(
                "childAgeBand", Map.of("options", List.of("만 4세", "아주 긴 나이 선택지라서 칼럼 길이 스무 자를 넘어요"))))));
        service.submit(submission("7세", 3));
        assertEquals(3, saved().getFormVersion());
    }

    @Test
    void currentFormIsEmptyWhenReadFails() {
        when(forms.findFirstByActiveTrue()).thenThrow(new IllegalStateException("db down"));
        assertTrue(service.currentForm().isEmpty());
    }

    @Test
    void storesWhoExperiencedAndRejectsUnknownValues() {
        var base = submission("7세", null);
        service.submit(withExperiencedBy(base, "GUARDIAN_ONLY"));
        assertEquals("GUARDIAN_ONLY", saved().getExperiencedBy());
        assertThrows(ApiException.class, () -> service.submit(withExperiencedBy(base, "SIBLING")));
    }

    @Test
    void oldAppsWithoutWhoExperiencedStillSubmit() {
        service.submit(submission("7세", null));
        assertNull(saved().getExperiencedBy());
    }

    private static CompletionSurveySubmission withExperiencedBy(CompletionSurveySubmission b, String experiencedBy) {
        return new CompletionSurveySubmission(b.storyId(), b.childAgeBand(), b.childEngagement(), b.inputUnderstanding(),
                b.helpNeeded(), b.childReactions(), b.disruptions(), b.reportHelpfulness(), b.bestAspect(), b.topPriority(),
                b.retryInterest(), b.oneLineReview(), b.reviewUsageConsent(), b.wantsNextStories(), b.contact(),
                b.contactConsent(), b.formVersion(), b.interviewParticipation(), b.interviewPhone(),
                b.interviewContactConsent(), b.trafficType(), experiencedBy, null, null, null, null, null, null);
    }

    private static CompletionSurveySubmission withoutChildObservation(String experiencedBy, List<String> emptyList) {
        var b = submission("7세", null);
        return new CompletionSurveySubmission(b.storyId(), b.childAgeBand(), null, null, " ", emptyList, emptyList,
                b.reportHelpfulness(), b.bestAspect(), b.topPriority(), b.retryInterest(), b.oneLineReview(),
                b.reviewUsageConsent(), b.wantsNextStories(), b.contact(), b.contactConsent(), b.formVersion(),
                b.interviewParticipation(), b.interviewPhone(), b.interviewContactConsent(), b.trafficType(), experiencedBy, null, null, null, null, null, null);
    }

    @Test
    void guardianOnlyMaySkipChildObservationQuestions() {
        service.submit(withoutChildObservation("GUARDIAN_ONLY", null));
        var answer = saved();
        assertEquals("GUARDIAN_ONLY", answer.getExperiencedBy());
        assertNull(answer.getChildEngagement());
        assertNull(answer.getInputUnderstanding());
        assertNull(answer.getHelpNeeded());
        assertNull(answer.getChildReactions());
        assertNull(answer.getDisruptions());
        assertEquals(5, answer.getReportHelpfulness());
    }

    @Test
    void guardianOnlyEmptyListsAreStoredAsNull() {
        service.submit(withoutChildObservation("GUARDIAN_ONLY", List.of()));
        assertNull(saved().getChildReactions());
        assertNull(saved().getDisruptions());
    }

    @Test
    void childAndOldAppsStillRequireChildObservationQuestions() {
        assertThrows(ApiException.class, () -> service.submit(withoutChildObservation("CHILD", null)));
        assertThrows(ApiException.class, () -> service.submit(withoutChildObservation(null, null)));
        verifyNoInteractions(repository);
    }

    @Test
    void guardianOnlyAnswersThatAreSentAreStillChecked() {
        var b = withExperiencedBy(submission("7세", null), "GUARDIAN_ONLY");
        service.submit(b);
        assertEquals(Integer.valueOf(4), saved().getChildEngagement());
        var badScale = new CompletionSurveySubmission(b.storyId(), b.childAgeBand(), 9, b.inputUnderstanding(),
                b.helpNeeded(), b.childReactions(), b.disruptions(), b.reportHelpfulness(), b.bestAspect(), b.topPriority(),
                b.retryInterest(), b.oneLineReview(), b.reviewUsageConsent(), b.wantsNextStories(), b.contact(),
                b.contactConsent(), b.formVersion(), b.interviewParticipation(), b.interviewPhone(),
                b.interviewContactConsent(), b.trafficType(), "GUARDIAN_ONLY", null, null, null, null, null, null);
        assertThrows(ApiException.class, () -> service.submit(badScale));
    }

    @Test
    void storesTrafficTypeSoQaSurveysStayOutOfStats() {
        service.submit(submission("7세", null));
        assertEquals("BETA", saved().getTrafficType());
        assertEquals("QA", CompletionSurveyService.trafficType(" qa "));
        assertEquals("DEV", CompletionSurveyService.trafficType("dev"));
        assertEquals("BETA", CompletionSurveyService.trafficType("staging"));
        assertEquals("BETA", CompletionSurveyService.trafficType(null));
    }

    private static final String INTERNAL_ONLY = "Q-Story 내부 개선에만 사용해 주세요";

    private static CompletionSurveySubmission shortForm(String experiencedBy, String ageBand, String enjoyment,
            String interview, String phone, Boolean consent) {
        return shortForm(experiencedBy, ageBand, enjoyment, "시작할 때만 도와줬어요", " 큐돌이를 좋아했어요 ", INTERNAL_ONLY,
                interview, phone, consent);
    }

    private static CompletionSurveySubmission shortForm(String experiencedBy, String ageBand, String enjoyment, String help,
            String review, String reviewUsage, String interview, String phone, Boolean consent) {
        return new CompletionSurveySubmission("SLEEP", ageBand, null, null, help, null,
                List.of("음성 인식"), null, "보호자 리포트", " 말을 더 잘 알아들었으면 ", "아이가 또 하고 싶다고 했어요",
                review, reviewUsage, null, null, null, null, interview, phone, consent, null, experiencedBy,
                "SHORT_V1", enjoyment, null, null, null, null);
    }

    @Test
    void shortFormStoresItsAnswersAndLeavesOldQuestionsEmpty() {
        service.submit(shortForm("CHILD", "4세 이하", "매우 즐거워했어요", "NO", null, null));
        var answer = saved();
        assertEquals("SHORT_V1", answer.getSurveySchema());
        assertEquals("CHILD", answer.getExperiencedBy());
        assertEquals("4세 이하", answer.getChildAgeBand());
        assertEquals("매우 즐거워했어요", answer.getChildEnjoyment());
        assertEquals("시작할 때만 도와줬어요", answer.getHelpNeeded());
        assertEquals(List.of("음성 인식"), answer.getDisruptions());
        assertEquals("말을 더 잘 알아들었으면", answer.getTopPriority());
        assertEquals("큐돌이를 좋아했어요", answer.getOneLineReview());
        assertEquals(INTERNAL_ONLY, answer.getReviewUsageConsent());
        assertNull(answer.getReportHelpfulness());
        assertNull(answer.getChildEngagement());
        assertNull(answer.getFormVersion());
        assertEquals("NO", answer.getInterviewParticipation());
    }

    @Test
    void shortFormGuardianOnlySkipsChildQuestions() {
        // 혼자 둘러본 경우 아이 문항(즐거움·도움)은 보내도 저장하지 않고, 안 보내도 통과한다.
        // 아이 연령은 12-22부터 두 갈래 공통 문항이라 남긴다.
        service.submit(shortForm("GUARDIAN_ONLY", "7세", "보통이에요", null, null, null, "NO", null, null));
        var answer = saved();
        assertEquals("GUARDIAN_ONLY", answer.getExperiencedBy());
        assertEquals("7세", answer.getChildAgeBand());
        assertNull(answer.getChildEnjoyment());
        assertNull(answer.getHelpNeeded());
        assertEquals("보호자 리포트", answer.getBestAspect());
        assertNull(answer.getOneLineReview());
        assertNull(answer.getReviewUsageConsent());
    }

    @Test
    void shortFormAcceptsDesignAnswersFrom1214AndOlderAgeBand() {
        // 12-14 시안 선택지. 나이는 "3세 이하"부터, 불편은 "음성 인식·AI 답변"이 한 줄, 5번에 "판단하기 어려워요"가 있다.
        for (String age : List.of("3세 이하", "4세", "10세 이상", "4세 이하")) {
            service.submit(new CompletionSurveySubmission("SLEEP", age, null, null, "혼자서 이용했어요", null,
                    List.of("특별한 불편은 없었어요"), null, "아이가 동화를 즐기는 모습", null, "판단하기 어려워요",
                    null, null, null, null, null, null, "NO", null, null, null, "CHILD", "SHORT_V1", "즐거워했어요", null, null, null, null));
        }
        service.submit(new CompletionSurveySubmission("SLEEP", "5세", null, null, "관찰하지 못했어요", null,
                List.of("음성 인식·AI 답변", "리포트 내용"), null, "보호자 리포트", null, "더 이용해 봐야 알겠어요",
                null, null, null, null, null, null, "NO", null, null, null, "CHILD", "SHORT_V1", "보통이에요", null, null, null, null));
        ArgumentCaptor<CompletionSurvey> captor = ArgumentCaptor.forClass(CompletionSurvey.class);
        verify(repository, org.mockito.Mockito.times(5)).save(captor.capture());
        assertEquals(List.of("3세 이하", "4세", "10세 이상", "4세 이하", "5세"),
                captor.getAllValues().stream().map(CompletionSurvey::getChildAgeBand).toList());
        var answer = captor.getValue();
        assertEquals(List.of("음성 인식·AI 답변", "리포트 내용"), answer.getDisruptions());
        assertEquals("보호자 리포트", answer.getBestAspect());
        assertEquals("더 이용해 봐야 알겠어요", answer.getRetryInterest());
    }

    @Test
    void shortFormAgeIsOptionalButChecked() {
        service.submit(shortForm("CHILD", null, "보통이에요", "NO", null, null));
        assertNull(saved().getChildAgeBand());
        assertThrows(ApiException.class,
                () -> service.submit(shortForm("CHILD", "11세", "보통이에요", "NO", null, null)));
    }

    @Test
    void shortFormRequiresWhoAndClosedAnswers() {
        assertThrows(ApiException.class, () -> service.submit(shortForm(null, "4세 이하", "보통이에요", "NO", null, null)));
        assertThrows(ApiException.class, () -> service.submit(shortForm("CHILD", "5세", null, "NO", null, null)));
        assertThrows(ApiException.class, () -> service.submit(shortForm("CHILD", "5세", "최고", "NO", null, null)));
        assertThrows(ApiException.class, () -> service.submit(
                shortForm("CHILD", "5세", "보통이에요", null, null, null, "NO", null, null)));
        verifyNoInteractions(repository);
    }

    @Test
    void shortFormReviewNeedsUsageAnswer() {
        assertThrows(ApiException.class, () -> service.submit(
                shortForm("CHILD", "5세", "보통이에요", "혼자서 이용했어요", "좋아요", null, "NO", null, null)));
        assertThrows(ApiException.class, () -> service.submit(
                shortForm("CHILD", "5세", "보통이에요", "혼자서 이용했어요", "좋아요", "한 줄 후기를 작성하지 않았어요", "NO", null, null)));
        verifyNoInteractions(repository);
    }

    @Test
    void shortFormInterviewIsRequired() {
        assertThrows(ApiException.class, () -> service.submit(shortForm("CHILD", "5세", "보통이에요", null, null, null)));
        assertThrows(ApiException.class, () -> service.submit(shortForm("CHILD", "5세", "보통이에요", "SKIPPED", null, null)));
        verifyNoInteractions(repository);
    }

    @Test
    void shortFormInterviewStillNeedsPhoneAndConsent() {
        assertThrows(ApiException.class,
                () -> service.submit(shortForm("CHILD", "5세", "보통이에요", "YES", "010-0000-0000", false)));
        service.submit(shortForm("CHILD", "5세", "보통이에요", "YES", "010-0000-0000", true));
        assertEquals("01000000000", saved().getInterviewPhone());
    }

    @Test
    void shortFormKeepsInterviewNameOnlyWhenOptedIn() {
        var yes = shortForm("CHILD", "5세", "보통이에요", "YES", "010-0000-0000", true);
        service.submit(withName(yes, "  김보호  "));
        assertEquals("김보호", saved().getInterviewName());
        org.mockito.Mockito.clearInvocations(repository);
        service.submit(withName(shortForm("CHILD", "5세", "보통이에요", "NO", null, null), "김보호"));
        assertEquals(null, saved().getInterviewName());
    }

    @Test
    void shortFormStoresGuardianNameForBothBranchesAndUsesItForInterview() {
        // 12-22 시안 2921:2418: 성함은 두 갈래 공통 문항이다. 인터뷰를 신청하면 따로 안 보내도 그 이름으로 남긴다.
        service.submit(withGuardian(shortForm("GUARDIAN_ONLY", "6세", null, null, null, null, "NO", null, null), " 김보호 "));
        var answer = saved();
        assertEquals("김보호", answer.getGuardianName());
        assertNull(answer.getInterviewName());
        org.mockito.Mockito.clearInvocations(repository);
        service.submit(withGuardian(shortForm("CHILD", "5세", "보통이에요", "YES", "010-0000-0000", true), "김보호"));
        answer = saved();
        assertEquals("김보호", answer.getGuardianName());
        assertEquals("김보호", answer.getInterviewName());
        org.mockito.Mockito.clearInvocations(repository);
        service.submit(shortForm("CHILD", "5세", "보통이에요", "NO", null, null));
        assertNull(saved().getGuardianName());
        assertThrows(ApiException.class,
                () -> service.submit(withGuardian(shortForm("CHILD", "5세", "보통이에요", "NO", null, null), "가".repeat(41))));
    }

    private static CompletionSurveySubmission withGuardian(CompletionSurveySubmission b, String name) {
        return new CompletionSurveySubmission(b.storyId(), b.childAgeBand(), b.childEngagement(), b.inputUnderstanding(),
                b.helpNeeded(), b.childReactions(), b.disruptions(), b.reportHelpfulness(), b.bestAspect(), b.topPriority(),
                b.retryInterest(), b.oneLineReview(), b.reviewUsageConsent(), b.wantsNextStories(), b.contact(),
                b.contactConsent(), b.formVersion(), b.interviewParticipation(), b.interviewPhone(),
                b.interviewContactConsent(), b.trafficType(), b.experiencedBy(), b.surveySchema(), b.childEnjoyment(),
                b.trialId(), b.trialToken(), b.interviewName(), name);
    }

    private static CompletionSurveySubmission withName(CompletionSurveySubmission b, String name) {
        return new CompletionSurveySubmission(b.storyId(), b.childAgeBand(), b.childEngagement(), b.inputUnderstanding(),
                b.helpNeeded(), b.childReactions(), b.disruptions(), b.reportHelpfulness(), b.bestAspect(), b.topPriority(),
                b.retryInterest(), b.oneLineReview(), b.reviewUsageConsent(), b.wantsNextStories(), b.contact(),
                b.contactConsent(), b.formVersion(), b.interviewParticipation(), b.interviewPhone(),
                b.interviewContactConsent(), b.trafficType(), b.experiencedBy(), b.surveySchema(), b.childEnjoyment(),
                b.trialId(), b.trialToken(), name, null);
    }

    @Test
    void unknownSchemaIsRejected() {
        var b = shortForm("CHILD", "5세", "보통이에요", "NO", null, null);
        var unknown = new CompletionSurveySubmission(b.storyId(), b.childAgeBand(), null, null, b.helpNeeded(), null,
                b.disruptions(), null, b.bestAspect(), null, b.retryInterest(), null, null, null, null, null, null,
                b.interviewParticipation(), null, null, null, b.experiencedBy(), "LONG_V9", b.childEnjoyment(), null, null, null, null);
        assertThrows(ApiException.class, () -> service.submit(unknown));
    }
}
