package com.qstory.backend.activity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.story.service.StoryRegistryService;
import com.qstory.backend.tutor.lesson.repository.LessonRepository;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/tutor/story-activities")
public class TutorActivityController {
    private final CurrentUserResolver users;
    private final TutorActivityRepository records;
    private final LessonRepository lessons;
    private final TutorStudentRepository students;
    private final StoryRegistryService stories;
    private final ObjectMapper mapper;
    public TutorActivityController(CurrentUserResolver users, TutorActivityRepository records, LessonRepository lessons,
            TutorStudentRepository students, StoryRegistryService stories, ObjectMapper mapper) {
        this.users = users; this.records = records; this.lessons = lessons; this.students = students; this.stories = stories; this.mapper = mapper;
    }
    public record Input(String storyId, String activityType, UUID lessonId, UUID tutorStudentId, Map<String, Object> payload) {}

    @GetMapping
    public List<TutorActivity> list(@RequestParam String storyId) {
        return records.findTop50ByOwnerIdAndStoryIdOrderByCreatedAtDesc(users.requireRole(Role.TUTOR).userId(), storyId);
    }

    @PostMapping @ResponseStatus(org.springframework.http.HttpStatus.CREATED) @Transactional
    public TutorActivity save(@RequestBody Input input) {
        var user = users.requireRole(Role.TUTOR);
        if (input.storyId() == null || input.activityType() == null || input.payload() == null) throw invalid();
        var story = stories.resolveCompanionChatContext(input.storyId(), input.activityType(), null, user).story();
        if (!story.catalog().activities().contains(input.activityType())) throw invalid();
        try { if (mapper.writeValueAsBytes(input.payload()).length > 16384) throw invalid(); }
        catch (com.fasterxml.jackson.core.JsonProcessingException error) { throw invalid(); }
        if (input.tutorStudentId() != null && students.findByIdAndTutor_IdAndDeletedAtIsNull(input.tutorStudentId(), user.userId()).isEmpty()) throw missing();
        if (input.lessonId() != null) {
            var lesson = lessons.findByIdAndTutor_Id(input.lessonId(), user.userId()).orElseThrow(TutorActivityController::missing);
            if (!lesson.getStoryIds().contains(input.storyId())) throw invalid();
            if (input.tutorStudentId() != null && lesson.getStudents().stream().noneMatch(student -> student.getId().equals(input.tutorStudentId()))) throw missing();
        }
        var record = new TutorActivity();
        record.setId(UUID.randomUUID()); record.setOwnerId(user.userId()); record.setLessonId(input.lessonId());
        record.setTutorStudentId(input.tutorStudentId()); record.setStoryId(input.storyId()); record.setActivityType(input.activityType());
        record.setPayload(input.payload()); record.setCreatedAt(Instant.now());
        return records.save(record);
    }
    private static ApiException invalid() { return ApiException.contractError(ErrorCode.VALIDATION_FAILED, "활동 기록과 수업 정보를 확인해 주세요."); }
    private static ApiException missing() { return ApiException.contractError(ErrorCode.NOT_FOUND, "수업이나 학생을 찾을 수 없어요.", 404); }
}
