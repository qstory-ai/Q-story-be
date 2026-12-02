package com.qstory.backend.completionsurvey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
                "연락처를 남기지 않았습니다", formVersion);
    }

    private static CompletionSurveyForm form(int version, Map<String, Object> questions) {
        var form = new CompletionSurveyForm();
        form.setVersion(version);
        form.setActive(true);
        form.setContent(Map.of("questions", questions));
        return form;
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
}
