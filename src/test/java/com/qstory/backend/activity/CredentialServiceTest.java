package com.qstory.backend.activity;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.qstory.backend.conversationrecord.ConversationAttribution;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 자격증 템플릿 합치기, 변수와 조사 채우기, 발급 기록(110). */
class CredentialServiceTest {
    private final CredentialTemplateRepository templates = mock(CredentialTemplateRepository.class);
    private final CredentialIssueRepository issues = mock(CredentialIssueRepository.class);
    private final CredentialService service = new CredentialService(templates, issues);
    private final UUID session = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID child = UUID.randomUUID();

    private static CredentialTemplate row(String job, String kind, String storyId, int version, Map<String, Object> content) {
        var row = new CredentialTemplate();
        row.setId(UUID.randomUUID()); row.setJob(job); row.setKind(kind); row.setStoryId(storyId);
        row.setVersion(version); row.setContent(content); row.setActive(true);
        return row;
    }

    private static Map<String, Object> license() {
        return Map.of(
                "cardTitle", "꼬마 기자 자격증",
                "fields", List.of(Map.of("label", "이름", "value", "{owner}"), Map.of("label", "{ordinal} 기사", "value", "{workTitle}")),
                "guide", "{editorComment}",
                "guideFallback", "{owner}의 {ordinal} 기사가 자격증에 기록됐어!");
    }

    @Test void storyRowOverridesDefaultKeyByKey() {
        var base = row("REPORTER", "LICENSE", null, 1, license());
        var story = row("REPORTER", "LICENSE", "SLEEP", 3, Map.of("cardTitle", "잠꾸러기 기자 자격증"));
        var resolved = CredentialService.resolve(List.of(story, base), "REPORTER", "LICENSE").orElseThrow();
        assertThat(resolved.content()).containsEntry("cardTitle", "잠꾸러기 기자 자격증").containsKey("fields");
        assertThat(resolved.row()).isSameAs(story);
        assertThat(CredentialService.resolve(List.of(base), "ROBOT", "LICENSE")).isEmpty();
    }

    @Test void templatesGroupByJobAndKind() {
        when(templates.findActiveFor("SLEEP")).thenReturn(List.of(
                row("REPORTER", "PASS", null, 1, Map.of("cardTitle", "꼬마 기자증")),
                row("REPORTER", "LICENSE", null, 1, license()),
                row("ROBOT", "LICENSE", null, 1, Map.of("cardTitle", "로봇공학자 자격증"))));
        var result = service.templates("SLEEP");
        assertThat(result).containsOnlyKeys("REPORTER", "ROBOT");
        assertThat(new TreeSet<Object>(((Map<?, ?>) result.get("REPORTER")).keySet())).containsExactly("LICENSE", "PASS");
    }

    @Test void templatesSurviveReadFailure() {
        when(templates.findActiveFor(any())).thenThrow(new IllegalStateException("db down"));
        assertThat(service.templates("SLEEP")).isEmpty();
    }

    @Test void fillsVariablesAndJosa() {
        assertThat(CredentialService.fill("{guest:을/를} 인터뷰했어", Map.of("guest", "두두"))).isEqualTo("두두를 인터뷰했어");
        assertThat(CredentialService.fill("{guest:을/를} 인터뷰했어", Map.of("guest", "곰돌"))).isEqualTo("곰돌을 인터뷰했어");
        assertThat(CredentialService.fill("{guest:을/를} 봤어", Map.of("guest", "R2"))).isEqualTo("R2를 봤어");
        // 모르는 변수는 비우고 남는 빈칸은 하나로 줄인다. 채운 값 안의 { }는 다시 풀지 않는다.
        assertThat(CredentialService.fill("「{title}」 {unknown} 인터뷰", Map.of("title", "{owner}"))).isEqualTo("「{owner}」 인터뷰");
    }

    @Test void childNameIsOptionalInPassGuide() {
        String guide = "{guest:을/를} 멋지게 인터뷰했어! 이제 {child:이는/는} 진짜 꼬마 기자야.";
        assertThat(CredentialService.fill(guide, Map.of("guest", "두두", "child", "아름"))).isEqualTo("두두를 멋지게 인터뷰했어! 이제 아름이는 진짜 꼬마 기자야.");
        assertThat(CredentialService.fill(guide, Map.of("guest", "두두", "child", "지우"))).isEqualTo("두두를 멋지게 인터뷰했어! 이제 지우는 진짜 꼬마 기자야.");
        assertThat(CredentialService.fill(guide, Map.of("guest", "두두"))).isEqualTo("두두를 멋지게 인터뷰했어! 이제 진짜 꼬마 기자야.");
    }

    @Test void blankGuideFallsBack() {
        var vars = Map.of("owner", "아름 기자", "ordinal", "두 번째", "workTitle", "잠 안 자는 두두", "editorComment", "");
        var rendered = CredentialService.render(license(), vars);
        assertThat(rendered).containsEntry("guide", "아름 기자의 두 번째 기사가 자격증에 기록됐어!").doesNotContainKey("guideFallback");
        assertThat(rendered.get("fields")).isEqualTo(List.of(
                Map.of("label", "이름", "value", "아름 기자"), Map.of("label", "두 번째 기사", "value", "잠 안 자는 두두")));

        var withComment = CredentialService.render(license(), Map.of("editorComment", "질문이 멋졌어!"));
        assertThat(withComment).containsEntry("guide", "질문이 멋졌어!");
    }

    @Test void issueSavesSnapshotForSignedInCaller() {
        var template = row("REPORTER", "LICENSE", null, 2, license());
        when(templates.findActiveFor("SLEEP")).thenReturn(List.of(template));
        when(issues.findTopBySessionIdAndUserIdAndJobAndKindOrderByIssuedAtDesc(session, user, "REPORTER", "LICENSE"))
                .thenReturn(Optional.empty());
        var work = UUID.randomUUID();

        var view = service.issue(new CredentialService.Issue("REPORTER", "LICENSE", "SLEEP", attribution(user), work,
                Map.of("owner", "아름 기자", "ordinal", "첫", "workTitle", "제목")));

        var saved = ArgumentCaptor.forClass(CredentialIssue.class);
        verify(issues).save(saved.capture());
        assertThat(saved.getValue().getTemplateId()).isEqualTo(template.getId());
        assertThat(saved.getValue().getTemplateVersion()).isEqualTo(2);
        assertThat(saved.getValue().getChildId()).isEqualTo(child);
        assertThat(saved.getValue().getWorkId()).isEqualTo(work);
        assertThat(view).containsEntry("id", saved.getValue().getId()).containsEntry("kind", "LICENSE");

        // 템플릿을 나중에 고쳐도 남긴 카드는 그대로다.
        var before = new HashMap<>(saved.getValue().getRendered());
        template.setContent(Map.of("cardTitle", "바뀐 이름"));
        assertThat(saved.getValue().getRendered()).isEqualTo(before);
    }

    @Test void sameSessionReusesTheCard() {
        when(templates.findActiveFor("SLEEP")).thenReturn(List.of(row("ROBOT", "LICENSE", null, 1, Map.of("cardTitle", "{workTitle}"))));
        var existing = new CredentialIssue();
        existing.setId(UUID.randomUUID());
        when(issues.findTopBySessionIdAndUserIdAndJobAndKindOrderByIssuedAtDesc(session, user, "ROBOT", "LICENSE"))
                .thenReturn(Optional.of(existing));

        var view = service.issue(new CredentialService.Issue("ROBOT", "LICENSE", "SLEEP", attribution(user), UUID.randomUUID(),
                Map.of("workTitle", "고친 로봇")));

        verify(issues).save(existing);
        assertThat(view).containsEntry("id", existing.getId());
        assertThat(existing.getRendered()).containsEntry("cardTitle", "고친 로봇");
    }

    @Test void anonymousGetsCardWithoutSaving() {
        when(templates.findActiveFor("SLEEP")).thenReturn(List.of(row("AUTHOR", "LICENSE", null, 1, Map.of("cardTitle", "동화 작가 자격증"))));
        var view = service.issue(new CredentialService.Issue("AUTHOR", "LICENSE", "SLEEP", attribution(null), null, Map.of()));
        assertThat(view).containsEntry("id", null);
        verify(issues, never()).save(any());
    }

    @Test void issueFailureReturnsNull() {
        when(templates.findActiveFor(any())).thenThrow(new IllegalStateException("db down"));
        assertThat(service.issue(new CredentialService.Issue("AUTHOR", "LICENSE", "SLEEP", attribution(user), null, Map.of()))).isNull();
    }

    private ConversationAttribution attribution(UUID userId) {
        return new ConversationAttribution(session, child, null, null, null, userId, userId == null ? null : "PARENT");
    }
}
