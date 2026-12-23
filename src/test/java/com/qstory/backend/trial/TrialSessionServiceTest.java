package com.qstory.backend.trial;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.storyreport.dto.StoryCompletionSummary;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrialSessionServiceTest {
    private final String token = "a".repeat(64);
    private final ObjectMapper json = new ObjectMapper();
    @Test void requiresSecretBeforeClaimAndExactOwnerAfterClaim() {
        UUID id = UUID.randomUUID(), owner = UUID.randomUUID();
        var anonymous = new TrialSessionService.Trial(id, UUID.randomUUID(), "SLEEP", null, TrialSessionService.tokenHash(token), "{}", 0);
        assertThatCode(() -> TrialSessionService.authorize(anonymous, token, null)).doesNotThrowAnyException();
        assertThatThrownBy(() -> TrialSessionService.authorize(anonymous, "b".repeat(64), null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> TrialSessionService.authorize(anonymous, anonymous.beta().toString(), null)).isInstanceOf(ApiException.class);
        var claimed = new TrialSessionService.Trial(id, anonymous.beta(), "SLEEP", owner, anonymous.hash(), "{}", 0);
        assertThatThrownBy(() -> TrialSessionService.authorize(claimed, token, null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> TrialSessionService.authorize(claimed, token, new CurrentUser(UUID.randomUUID(),Role.PARENT,null))).isInstanceOf(ApiException.class);
        assertThatCode(() -> TrialSessionService.authorize(claimed, null, new CurrentUser(owner,Role.PARENT,null))).doesNotThrowAnyException();
    }
    @Test void rejectsInvalidOrOversizedCheckpointsAndInlineMedia() {
        assertThatCode(() -> TrialSessionService.validateSnapshot("PRE_READING", 1, json.createObjectNode().put("completed",true))).doesNotThrowAnyException();
        assertThatThrownBy(() -> TrialSessionService.validateSnapshot("OTHER",1,json.createObjectNode())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> TrialSessionService.validateSnapshot("ROBOT",0,json.createObjectNode())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> TrialSessionService.validateSnapshot("ROBOT",1,json.createObjectNode().put("photo","data:image/png;base64,abc"))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> TrialSessionService.validateSnapshot("ROBOT",1,json.createObjectNode().put("text","a".repeat(131072)))).isInstanceOf(ApiException.class);
    }
    @Test void storesOnlyHashOfCapability() {
        assertThat(TrialSessionService.tokenHash(token)).hasSize(64).isNotEqualTo(token);
        assertThatThrownBy(() -> TrialSessionService.tokenHash(null)).isInstanceOf(ApiException.class);
    }
    @Test void credentialOwnerUsesTheChildNameLikeTheMemberScreens() {
        assertThat(TrialSessionService.ownerName("REPORTER", "김민서", Map.of())).isEqualTo("김민서 기자");
        assertThat(TrialSessionService.ownerName("AUTHOR", "김민서", Map.of())).isEqualTo("김민서 작가");
        assertThat(TrialSessionService.ownerName("ROBOT", "김민서", Map.of())).isEqualTo("김민서 박사");
        // 집 짓기 이야기는 문구의 이름 칸을 따른다.
        assertThat(TrialSessionService.ownerName("ROBOT", "김민서", Map.of("ROBOT", Map.of("designerNamed", "{name} 건축가")))).isEqualTo("김민서 건축가");
        assertThat(TrialSessionService.ownerName("ROBOT", " ", Map.of())).isEqualTo("꼬마 박사");
    }
    @Test void childActivityTimeStaysInsideTheReportWindow() {
        Instant done = Instant.parse("2026-12-23T10:00:00Z");
        var completion = new StoryCompletionSummary(UUID.randomUUID(), "SLEEP", done, 600, null, null, null, null, "HOME", 0, "COMPLETED", null);
        assertThat(TrialSessionService.reportTime(done.minusSeconds(3600), completion)).isEqualTo(done.minusSeconds(600));
        assertThat(TrialSessionService.reportTime(done.plusSeconds(60), completion)).isEqualTo(done);
        assertThat(TrialSessionService.reportTime(done.minusSeconds(60), completion)).isEqualTo(done.minusSeconds(60));
        assertThat(TrialSessionService.reportTime(done.minusSeconds(3600), null)).isEqualTo(done.minusSeconds(3600));
    }
}
