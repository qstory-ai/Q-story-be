package com.qstory.backend.qa;

import static com.qstory.backend.qa.QaWorkspaceService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.service.QaAccessService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

class QaWorkspaceServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final QaAccessService access = mock(QaAccessService.class);
    private final QaWorkspaceService service = new QaWorkspaceService(jdbc, new ObjectMapper(), access);
    private final UUID user = UUID.randomUUID();
    private Screen screen() { return new Screen("HG", "헨젤과 그레텔", "author", "talk2", "normal", "talk:2:reply"); }
    private void approved() { when(access.requireQa()).thenReturn(AppUser.builder().id(user).build()); }

    @Test void allReadAndWriteOperationsRequireServerApprovalBeforeDatabaseAccess() {
        when(access.requireQa()).thenThrow(ApiException.contractError(ErrorCode.FORBIDDEN, "pending", 403));
        List<Runnable> calls = List.of(
                () -> service.checks("HG"), () -> service.check(null), () -> service.issues(0, "", null),
                () -> service.issue(UUID.randomUUID()), () -> service.report(null), () -> service.review(UUID.randomUUID(), null),
                () -> service.screens(), () -> service.visit(null), () -> service.favorite(null));
        for (Runnable call : calls) assertEquals(403, assertThrows(ApiException.class, call::run).statusCode());
        verifyNoInteractions(jdbc);
    }

    @ParameterizedTest @ValueSource(strings = {"../HG", "HG?role=STAFF", "https://evil.invalid", "HG#secret", ""})
    void userInputCannotConstructAnExternalOrAmbiguousScreenLink(String id) {
        assertThrows(ApiException.class, () -> path(new Screen(id, "book", "author", "talk", "normal", "")));
    }

    @Test void validatesCheckpointAndScenarioCombinationAndBuildsCanonicalLink() {
        assertEquals("/admin/qa/HG/author?step=talk2", path(screen()));
        assertEquals("/admin/qa/HG/author?step=talk2&scenario=stt-failed", path(new Screen("HG", "book", "author", "talk2", "stt-failed", "")));
        assertThrows(ApiException.class, () -> path(new Screen("HG", "book", "after", "pick", "stt-failed", "")));
        assertThrows(ApiException.class, () -> path(new Screen("HG", "book", "author", "view", "reply-delay", "")));
        assertThrows(ApiException.class, () -> path(new Screen("HG", "book", "author", "not-a-step", "normal", "")));
        assertThrows(ApiException.class, () -> path(new Screen("HG", "book", "author", "talk", null, "")));
    }

    @Test void acceptsReadingAndAccountScreens() {
        assertEquals("/admin/qa/HG/reading?step=question", path(new Screen("HG", "book", "reading", "question", "normal", "")));
        assertEquals("/admin/qa/ACCOUNT/account?step=signupParent", path(new Screen("ACCOUNT", "계정 화면", "account", "signupParent", "normal", "")));
        assertEquals("/admin/qa/ACCOUNT/account?step=signupParentTerms", path(new Screen("ACCOUNT", "계정 화면", "account", "signupParentTerms", "normal", "")));
        assertEquals("/admin/qa/ACCOUNT/account?step=onboardingParent", path(new Screen("ACCOUNT", "계정 화면", "account", "onboardingParent", "normal", "")));
        assertThrows(ApiException.class, () -> path(new Screen("ACCOUNT", "계정 화면", "account", "talk", "normal", "")));
        assertThrows(ApiException.class, () -> path(new Screen("ACCOUNT", "계정 화면", "account", "login", "stt-failed", "")));
        assertEquals("/admin/qa/HG/author?step=ingredients", path(new Screen("HG", "book", "author", "ingredients", "normal", "")));
    }

    @ParameterizedTest @ValueSource(strings = {"", "1home", "home?x=1", "home&scenario=mic-denied", "a/b", "../x", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    void appPageStepsMustBeSimpleNames(String step) {
        assertThrows(ApiException.class, () -> path(new Screen("APP", "앱 화면", "pages", step, "normal", "")));
    }

    @Test void acceptsAppPageSteps() {
        assertEquals("/admin/qa/APP/pages?step=mypageChildren", path(new Screen("APP", "앱 화면", "pages", "mypageChildren", "normal", "")));
        assertThrows(ApiException.class, () -> path(new Screen("APP", "앱 화면", "pages", "home", "mic-denied", "")));
    }

    @Test void acceptsTrialFlowStepsOnAnyBook() {
        assertEquals("/admin/qa/HG/trial?step=lastScene", path(new Screen("HG", "헨젤과 그레텔", "trial", "lastScene", "normal", "")));
        assertEquals("/admin/qa/RR/trial?step=saveTrial", path(new Screen("RR", "빨간 모자", "trial", "saveTrial", "normal", "")));
        assertEquals("/admin/qa/ADVENTURE/adventure?step=advRead", path(new Screen("ADVENTURE", "그림책 모험대", "adventure", "advRead", "normal", "")));
        assertThrows(ApiException.class, () -> path(new Screen("ADVENTURE", "그림책 모험대", "adventure", "../x", "normal", "")));
        assertThrows(ApiException.class, () -> path(new Screen("HG", "헨젤과 그레텔", "trial", "../x", "normal", "")));
        assertThrows(ApiException.class, () -> path(new Screen("HG", "헨젤과 그레텔", "trial", "start", "mic-denied", "")));
    }

    @Test void boundsReportsBeforeAnyWrite() {
        approved();
        assertThrows(ApiException.class, () -> service.report(new Report(UUID.randomUUID(), screen(), " ", List.of(), "")));
        assertThrows(ApiException.class, () -> service.report(new Report(UUID.randomUUID(), screen(), "x".repeat(4001), List.of(), "")));
        assertThrows(ApiException.class, () -> service.report(new Report(UUID.randomUUID(), screen(), "bug", List.of(new Message("TOKEN", "secret", "", false)), "")));
        assertThrows(ApiException.class, () -> service.report(new Report(UUID.randomUUID(), screen(), "bug", java.util.Collections.nCopies(101, new Message("CHILD", "x", "", false)), "")));
        assertThrows(ApiException.class, () -> service.report(new Report(UUID.randomUUID(), screen(), "bug", java.util.Collections.nCopies(30, new Message("CHILD", "x".repeat(4000), "", false)), "")));
        verifyNoInteractions(jdbc);
    }

    @Test void staleChecklistVersionDoesNotOverwriteANewReview() {
        approved();
        assertEquals(409, assertThrows(ApiException.class, () -> service.check(new CheckRequest(screen(), Status.RETEST, 3, "abc1234"))).statusCode());
        verify(jdbc).update(startsWith("update qa_check"), eq("RETEST"), eq(user), eq("abc1234"), eq(path(screen())), eq(3));
    }

    @Test void cannotPassAChecklistWhileLinkedBugsAreUnresolved() {
        approved();
        when(jdbc.queryForObject(startsWith("select count(*) from qa_issue"), eq(Integer.class), eq(path(screen())))).thenReturn(1);
        assertEquals(400, assertThrows(ApiException.class, () -> service.check(new CheckRequest(screen(), Status.PASSED, 3, "v"))).statusCode());
        verify(jdbc, never()).update(startsWith("update qa_check"), any(), any(), any(), any(), any());
    }

    @Test void navigationWritesAreBoundToTheCallerAndKeepOnlyThirtyRecentScreens() {
        approved();
        when(jdbc.queryForObject(startsWith("select count(*) from qa_screen"), eq(Integer.class), eq(user), anyString())).thenReturn(0);
        service.visit(screen());
        verify(jdbc).update(startsWith("insert into qa_screen"), eq(user), eq(path(screen())), anyString());
        verify(jdbc).update(contains("limit 30"), eq(user), eq(user));
        service.favorite(new Favorite(screen(), true));
        verify(jdbc).queryForObject(contains("app_user"), eq(UUID.class), eq(user));
        verify(jdbc).update(contains("favorite=excluded.favorite"), eq(user), eq(path(screen())), anyString(), eq(true));
    }

    @Test void rejectsInvalidPaginationAndReviewStatuses() {
        approved();
        assertThrows(ApiException.class, () -> service.issues(-1, "", null));
        assertThrows(ApiException.class, () -> service.issues(10001, "", null));
        assertThrows(ApiException.class, () -> service.review(UUID.randomUUID(), new Review(Status.UNREVIEWED, 1, "")));
        assertThrows(ApiException.class, () -> service.review(UUID.randomUUID(), new Review(Status.PASSED, 0, "")));
        verifyNoInteractions(jdbc);
    }

    @Test void screenshotMustBeSmallRealImage() {
        String jpeg = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0});
        assertEquals("image/jpeg", QaWorkspaceService.screenshot(jpeg).contentType());
        assertNull(QaWorkspaceService.screenshot(" "));
        String fakePng = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString("<svg>hello</svg>".getBytes());
        assertThrows(ApiException.class, () -> QaWorkspaceService.screenshot(fakePng));
        assertThrows(ApiException.class, () -> QaWorkspaceService.screenshot("data:image/svg+xml;base64,PHN2Zz4="));
        String huge = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(new byte[QaWorkspaceService.MAX_SCREENSHOT_BYTES + 10]);
        assertThrows(ApiException.class, () -> QaWorkspaceService.screenshot(huge));
    }
}
