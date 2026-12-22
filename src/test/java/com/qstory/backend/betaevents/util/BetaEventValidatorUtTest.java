package com.qstory.backend.betaevents.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.betaevents.EventName;
import com.qstory.backend.betaevents.EventSource;
import com.qstory.backend.common.error.ApiException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Q-40 UT 이벤트 - 앱 화면 이벤트는 APP 출처로만, 정해진 키만 받는다. */
class BetaEventValidatorUtTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final BetaEventValidator validator = new BetaEventValidator();

    private JsonNode event(String name, String source, String metadata) throws Exception {
        return mapper.readTree("""
                {"event_id":"%s","session_id":"%s","event_name":"%s","source":"%s",
                 "occurred_at":"%s","schema_version":1,"metadata":%s}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), name, source, Instant.now(), metadata));
    }

    @Test
    void appEventsAreAcceptedFromTheAppSource() throws Exception {
        var parsed = validator.parse(event("class_join", "app", "{\"step\":\"error\",\"error_code\":\"CODE_NOT_FOUND\",\"via\":\"code_input\"}"));
        assertThat(parsed.eventName()).isEqualTo(EventName.CLASS_JOIN);
        assertThat(parsed.source()).isEqualTo(EventSource.APP);

        var report = validator.parse(event("report_viewed", "app",
                "{\"kind\":\"HOME\",\"source\":\"live\",\"completion_id\":\"" + UUID.randomUUID() + "\",\"viewer_role\":\"PARENT\"}"));
        assertThat(report.metadata()).containsKey("completion_id");

        var started = validator.parse(event("story_started", "player",
                "{\"resume\":false,\"entry_source\":\"home_hero\",\"play_setting\":\"HOME\",\"play_session_id\":\"" + UUID.randomUUID() + "\"}"));
        assertThat(started.metadata()).containsEntry("play_setting", "HOME");
    }

    @Test
    void appEventsFromTheWrongSourceOrWithUnknownKeysAreRejected() {
        assertThatThrownBy(() -> validator.parse(event("signup_started", "player", "{\"role\":\"PARENT\"}")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.parse(event("child_registered", "app", "{\"name\":\"서아\"}")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void introCircleDragIsALandingEventWithTheCircleNameOnly() throws Exception {
        var parsed = validator.parse(event("intro_circle_drag", "landing", "{\"circle\":\"discover\",\"traffic_type\":\"beta\"}"));
        assertThat(parsed.eventName()).isEqualTo(EventName.INTRO_CIRCLE_DRAG);
        assertThat(parsed.metadata()).containsEntry("circle", "discover");
        assertThatThrownBy(() -> validator.parse(event("intro_circle_drag", "app", "{\"circle\":\"discover\"}")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.parse(event("intro_circle_drag", "landing", "{\"x\":12}")))
                .isInstanceOf(ApiException.class);
        for (String name : new String[] {"express", "explore"}) {
            assertThat(validator.parse(event("intro_circle_drag", "landing", "{\"circle\":\"" + name + "\"}"))
                    .metadata()).containsEntry("circle", name);
        }
        for (String bad : new String[] {"{\"circle\":\"other\"}", "{\"circle\":\"DISCOVER\"}", "{\"circle\":1}", "{}"}) {
            assertThatThrownBy(() -> validator.parse(event("intro_circle_drag", "landing", bad)))
                    .isInstanceOf(ApiException.class);
        }
    }

    @Test
    void winterPreregEventsComeFromTheAppOrTheLandingWithTheirEntryRoute() throws Exception {
        var view = validator.parse(event("winter_prereg_view", "app",
                "{\"event_code\":\"winter-2027-1\",\"page\":\"detail\",\"entry_from\":\"email\"}"));
        assertThat(view.eventName()).isEqualTo(EventName.WINTER_PREREG_VIEW);
        assertThat(view.metadata()).containsEntry("entry_from", "email");

        var submitted = validator.parse(event("winter_prereg_submitted", "landing",
                "{\"event_code\":\"winter-2027-1\",\"utm_source\":\"instagram\",\"utm_campaign\":\"winter_beta\"}"));
        assertThat(submitted.eventName()).isEqualTo(EventName.WINTER_PREREG_SUBMITTED);
        assertThat(submitted.source()).isEqualTo(EventSource.LANDING);
        assertThat(submitted.metadata()).containsEntry("utm_source", "instagram");

        assertThatThrownBy(() -> validator.parse(event("winter_prereg_view", "player", "{\"entry_from\":\"email\"}")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> validator.parse(event("winter_prereg_submitted", "app", "{\"email\":\"a@b.c\"}")))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void entryFromIsACommonKeyButOtherAppEventsKeepTheirSource() throws Exception {
        var entry = validator.parse(event("app_entry", "app", "{\"entry_from\":\"home_banner\"}"));
        assertThat(entry.metadata()).containsEntry("entry_from", "home_banner");
        assertThatThrownBy(() -> validator.parse(event("app_entry", "landing", "{}")))
                .isInstanceOf(ApiException.class);
    }
}
