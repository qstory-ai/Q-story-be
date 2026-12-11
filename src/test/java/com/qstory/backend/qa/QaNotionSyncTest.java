package com.qstory.backend.qa;

import static com.qstory.backend.qa.QaWorkspaceService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.config.QaNotionProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class QaNotionSyncTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final NotionQaClient notion = mock(NotionQaClient.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private final QaNotionProperties props = new QaNotionProperties(true, "secret", "db1", "https://dev.qstory.ai.kr/", "개발");
    private final Instant now = Instant.parse("2026-12-12T03:00:00Z");
    private final QaNotionSync sync = new QaNotionSync(props, notion, jdbc, tx, new ObjectMapper(), Clock.fixed(now, ZoneOffset.UTC));

    @SuppressWarnings("unchecked")
    private void runTransactions() {
        doAnswer(inv -> { ((Consumer<TransactionStatus>) inv.getArgument(0)).accept(mock(TransactionStatus.class)); return null; })
                .when(tx).executeWithoutResult(any());
    }

    @Test void notionStatusMapsToServerStatus() {
        assertEquals(Status.PASSED, QaNotionSync.serverStatus("Done"));
        assertEquals(Status.RETEST, QaNotionSync.serverStatus("개발 완료 · 검증 필요"));
        for (String s : List.of("개발 대기", "In progress", "PR 올림 · 머지 대기", "검증 실패 · 재수정", "기획 결정 · 개발 보류"))
            assertEquals(Status.ISSUE, QaNotionSync.serverStatus(s), s);
    }

    @Test void serverChangeOnlyRewritesNotionWhenMeaningDiffers() {
        assertNull(QaNotionSync.notionStatusFor(Status.ISSUE, "In progress"));
        assertNull(QaNotionSync.notionStatusFor(Status.PASSED, "Done"));
        assertEquals("Done", QaNotionSync.notionStatusFor(Status.PASSED, "PR 올림 · 머지 대기"));
        assertEquals("개발 완료 · 검증 필요", QaNotionSync.notionStatusFor(Status.RETEST, "In progress"));
        assertEquals("검증 실패 · 재수정", QaNotionSync.notionStatusFor(Status.ISSUE, "개발 완료 · 검증 필요"));
    }

    @Test void screenMapsToCardSelects() {
        Screen hg = new Screen("HG", "헨젤과 그레텔", "reading", "question", "normal", "");
        assertEquals("헨젤과 그레텔", QaNotionSync.book(hg));
        assertEquals("독서 중", QaNotionSync.stage(hg));
        assertEquals("질문 개입", QaNotionSync.activity(hg));
        Screen sleep = new Screen("S", "나 대신 좀 자줘", "robot", "talk", "normal", "");
        assertEquals("나 대신 좀 자 줘", QaNotionSync.book(sleep));
        assertEquals("독서 후", QaNotionSync.stage(sleep));
        assertEquals("나만의 로봇", QaNotionSync.activity(sleep));
        Screen account = new Screen("account", null, "account", "login", "normal", "");
        assertEquals("공통 · 웹사이트", QaNotionSync.book(account));
        assertEquals("공통", QaNotionSync.stage(account));
        assertNull(QaNotionSync.activity(new Screen("HG", "헨젤과 그레텔", "after", "x", "normal", "")));
    }

    @Test void titleUsesFirstLineAndLongTextIsSplit() {
        assertEquals("버튼이 안 눌려요", QaNotionSync.title("  버튼이 안 눌려요\n자세히는..."));
        assertEquals("QA 제보", QaNotionSync.title("  "));
        assertEquals(80, QaNotionSync.title("가".repeat(200)).length());
        assertEquals(3, QaNotionSync.chunks("a".repeat(4000), 1900).size());
    }

    @Test void newIssueBecomesCardWithLabelLinkAndPendingStatus() {
        UUID id = UUID.randomUUID();
        when(jdbc.queryForList(startsWith("select id from qa_issue where notion_page_id is null"), eq(UUID.class))).thenReturn(List.of(id));
        when(jdbc.queryForMap(anyString(), eq(id))).thenReturn(Map.of(
                "screen", "{\"storyId\":\"HG\",\"storyTitle\":\"헨젤과 그레텔\",\"activity\":\"author\",\"step\":\"talk2\",\"scenario\":\"normal\",\"runtimeStage\":\"\"}",
                "description", "그림이 안 나와요\n두 번째 줄", "transcript", "[{\"role\":\"CHILD\",\"text\":\"안녕\",\"at\":\"\",\"sample\":false}]",
                "release", "1.2.0", "status", "ISSUE", "created_at", Timestamp.from(now), "reporter", "토니"));
        when(notion.create(any(), any(), any(), any())).thenReturn("page-1");

        sync.createCards();

        @SuppressWarnings("unchecked")
        var propsCaptor = org.mockito.ArgumentCaptor.forClass((Class<Map<String, Object>>) (Class<?>) Map.class);
        verify(notion).create(eq("secret"), eq("db1"), propsCaptor.capture(), anyList());
        String json = propsCaptor.getValue().toString();
        assertTrue(json.contains("[개발] 그림이 안 나와요"), json);
        assertTrue(json.contains("name=개발 대기"), json);
        assertTrue(json.contains("name=동화 작가"), json);
        assertTrue(json.contains("https://dev.qstory.ai.kr/admin/issues?issue=" + id), json);
        assertTrue(json.contains("2026-12-12"), json);
        verify(jdbc).update(startsWith("update qa_issue set notion_page_id=?"), eq("page-1"), eq("개발 대기"), eq(id));
    }

    @Test void notionDoneClosesIssueAndRecomputesScreenStatus() {
        runTransactions();
        UUID id = UUID.randomUUID();
        when(notion.editedSince(eq("secret"), eq("db1"), any())).thenReturn(List.of(new NotionQaClient.Card("page-1", "Done"), new NotionQaClient.Card("other", "Done")));
        when(jdbc.queryForList(anyString(), eq("page-1"))).thenReturn(List.of(Map.of("id", id, "path", "HG/author/talk2", "status", "ISSUE", "notion_status", "In progress")));
        when(jdbc.queryForList(anyString(), eq("other"))).thenReturn(List.of());
        when(jdbc.queryForObject(startsWith("select case"), eq(String.class), eq("HG/author/talk2"))).thenReturn("PASSED");

        sync.pull();

        verify(jdbc).queryForObject("select path from qa_check where path=? for update", String.class, "HG/author/talk2");
        verify(jdbc).update(contains("status=?, version=version+1"), eq("Done"), eq("PASSED"), eq(id));
        verify(jdbc).update(startsWith("update qa_check set status=?"), eq("PASSED"), eq("HG/author/talk2"));
    }

    @Test void notionMoveWithinSameMeaningOnlyRemembersStatus() {
        runTransactions();
        UUID id = UUID.randomUUID();
        when(notion.editedSince(any(), any(), any())).thenReturn(List.of(new NotionQaClient.Card("page-1", "In progress")));
        when(jdbc.queryForList(anyString(), eq("page-1"))).thenReturn(List.of(Map.of("id", id, "path", "p", "status", "ISSUE", "notion_status", "개발 대기")));

        sync.pull();

        verify(jdbc).update("update qa_issue set notion_status=? where id=?", "In progress", id);
        verify(jdbc, never()).update(startsWith("update qa_check"), any(Object[].class));
    }

    @Test void unchangedNotionCardIsSkipped() {
        when(notion.editedSince(any(), any(), any())).thenReturn(List.of(new NotionQaClient.Card("page-1", "Done")));
        when(jdbc.queryForList(anyString(), eq("page-1"))).thenReturn(List.of(Map.of("id", UUID.randomUUID(), "path", "p", "status", "PASSED", "notion_status", "Done")));
        sync.pull();
        verifyNoInteractions(tx);
    }

    @Test void qaPageReviewPushesStatusToNotion() {
        UUID passed = UUID.randomUUID(), same = UUID.randomUUID();
        when(jdbc.queryForList(startsWith("select id, status, notion_page_id"))).thenReturn(List.of(
                Map.of("id", passed, "status", "PASSED", "notion_page_id", "page-1", "notion_status", "개발 완료 · 검증 필요"),
                Map.of("id", same, "status", "ISSUE", "notion_page_id", "page-2", "notion_status", "In progress")));

        sync.push();

        verify(notion).setStatus("secret", "page-1", "Done");
        verify(notion, never()).setStatus(any(), eq("page-2"), any());
        verify(jdbc).update(startsWith("update qa_issue set notion_status=?"), eq("Done"), eq(passed), eq("개발 완료 · 검증 필요"));
    }

    @Test void offWithoutTokenOrWhenDisabled() {
        new QaNotionSync(new QaNotionProperties(true, " ", "db1", null, null), notion, jdbc, tx, new ObjectMapper()).run();
        new QaNotionSync(new QaNotionProperties(false, "secret", "db1", null, null), notion, jdbc, tx, new ObjectMapper()).run();
        verifyNoInteractions(notion, jdbc);
    }

    @Test void notionFailureIsLoggedAndRetriedNextRun() {
        when(jdbc.queryForList(anyString(), eq(UUID.class))).thenReturn(List.of());
        when(notion.editedSince(any(), any(), any())).thenThrow(new NotionQaClient.NotionException("POST /databases/*/query 502"));
        assertDoesNotThrow(sync::run);
    }
}
