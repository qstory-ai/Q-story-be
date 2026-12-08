package com.qstory.backend.tutor.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.storyreport.entity.StoryCompletion;
import com.qstory.backend.tutor.entity.TutorStudent;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** FE 계약: 보호자 반·수업 리포트 목록 한 줄에 참여 학생 수와 끝난 상태가 실린다. */
class TutorReportSummaryJsonTest {

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void classSessionCarriesParticipantCountAndEndStatus() {
        AppUser tutor = AppUser.builder().id(UUID.randomUUID()).displayName("김선생").build();
        List<TutorStudent> students = List.of(
                TutorStudent.builder().id(UUID.randomUUID()).name("별이").build(),
                TutorStudent.builder().id(UUID.randomUUID()).name("햇님").build(),
                TutorStudent.builder().id(UUID.randomUUID()).name("달님").build());
        StoryCompletion completion = StoryCompletion.builder().id(UUID.randomUUID()).user(tutor).storyId("HG")
                .groupSession(true).participants(new LinkedHashSet<>(students)).endStatus("EXITED")
                .completedAt(Instant.now()).build();

        JsonNode json = mapper.valueToTree(TutorReportSummary.of(completion, "별이"));

        assertEquals("CLASS", json.get("sessionKind").asText());
        assertEquals(3, json.get("participantCount").asInt());
        assertEquals("EXITED", json.get("endStatus").asText());
        assertEquals("별이", json.get("studentName").asText());
    }

    @Test
    void homeDefaultsToCompletedWithNoParticipants() {
        AppUser tutor = AppUser.builder().id(UUID.randomUUID()).displayName("이선생").build();
        StoryCompletion completion = StoryCompletion.builder().id(UUID.randomUUID()).user(tutor).storyId("HG")
                .completedAt(Instant.now()).build();

        JsonNode json = mapper.valueToTree(TutorReportSummary.of(completion, "별이"));

        assertEquals(0, json.get("participantCount").asInt());
        assertEquals("COMPLETED", json.get("endStatus").asText());
    }
}
