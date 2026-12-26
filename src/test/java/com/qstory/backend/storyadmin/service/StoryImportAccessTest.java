package com.qstory.backend.storyadmin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.story.entity.Story;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** story.yaml의 access 블록이 있으면 그대로 맞추고, 없으면 기존 값을 건드리지 않는다. */
class StoryImportAccessTest {

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode access(String body) throws Exception {
        return json.readTree("{\"access\":" + body + "}").path("access");
    }

    @Test
    void accessBlockSetsEntitlementAndOpeningInstant() throws Exception {
        Story story = Story.builder().id("SN").build();
        StoryImportService.applyAccess(story,
                access("{\"requiresEntitlement\":true,\"opensAt\":\"2027-01-04T00:00:00+09:00\"}"));
        assertTrue(story.isRequiresEntitlement());
        assertEquals(Instant.parse("2027-01-03T15:00:00Z"), story.getOpensAt());
    }

    @Test
    void missingBlockKeepsWhatWasThere() throws Exception {
        Story story = Story.builder().id("HG").requiresEntitlement(true).opensAt(Instant.EPOCH).build();
        StoryImportService.applyAccess(story, json.readTree("{}").path("access"));
        assertTrue(story.isRequiresEntitlement());
        assertEquals(Instant.EPOCH, story.getOpensAt());
    }

    @Test
    void blockWithoutOpensAtClearsTheDateAndDefaultsToFree() throws Exception {
        Story story = Story.builder().id("SN").requiresEntitlement(true).opensAt(Instant.EPOCH).build();
        StoryImportService.applyAccess(story, access("{}"));
        assertFalse(story.isRequiresEntitlement());
        assertNull(story.getOpensAt());
    }

    @Test
    void dateWithoutOffsetIsRejected() throws Exception {
        Story story = Story.builder().id("SN").build();
        ApiException error = assertThrows(ApiException.class,
                () -> StoryImportService.applyAccess(story, access("{\"opensAt\":\"2027-01-04\"}")));
        assertEquals(ErrorCode.INVALID_PAYLOAD, error.code());
        assertThrows(ApiException.class,
                () -> StoryImportService.applyAccess(story, access("{\"requiresEntitlement\":\"yes\"}")));
    }
}
