package com.qstory.backend.activity;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.identity.security.CurrentUserResolver;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * 활동 세션(db/schema/109) 열람과 마치기.
 *
 * <ul>
 *   <li>POST /v1/activity-sessions/{id}/finish: 세션을 마친 것으로 두고, 꼬마 기자단이면 마지막 기사를 보호자 메일로 보낼 차례에 올린다.</li>
 *   <li>GET /v1/activity-sessions?activity=: 활동별 세션 목록. 내가 한 세션, 부모면 연결된 학생의 세션도 함께.</li>
 *   <li>GET /v1/activity-sessions/{id}: 한 세션의 턴(질문 · 아이 답 · 돌아온 말)과 결과, 메일 상태.</li>
 * </ul>
 */
@RestController
@RequestMapping("/v1/activity-sessions")
public class ActivitySessionController {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.qstory.backend.trial.TrialActivityAccess trialAccess;
    private final ActivitySessionRepository sessions;
    private final ActivityTurnRepository turns;
    private final ActivityWorkRecordRepository works;
    private final ActivityReportMailRepository mails;
    private final ActivityReportMailService mailer;
    private final TutorStudentRepository students;
    private final CurrentUserResolver users;

    public ActivitySessionController(ActivitySessionRepository sessions, ActivityTurnRepository turns,
            ActivityWorkRecordRepository works, ActivityReportMailRepository mails, ActivityReportMailService mailer,
            TutorStudentRepository students, CurrentUserResolver users) {
        this.sessions = sessions; this.turns = turns; this.works = works; this.mails = mails;
        this.mailer = mailer; this.students = students; this.users = users;
    }

    /** 익명 체험도 마칠 수 있다(세션도 익명일 때). 메일은 로그인한 활동만 보낸다. */
    @PostMapping("/{id}/finish")
    public Map<String, Object> finish(@PathVariable UUID id) {
        CurrentUser caller = users.currentOrNull();
        if (trialAccess != null) trialAccess.check(id, caller);
        UUID callerId = caller == null ? null : caller.userId();
        ActivitySession session = sessions.findById(id).orElse(null);
        boolean hasWork = works.findTopBySessionIdAndActivityOrderByCreatedAtDesc(id, "REPORTER")
                .filter(work -> Objects.equals(work.getUserId(), callerId)).isPresent();
        if (session != null && !Objects.equals(session.getUserId(), callerId)) throw notFound();
        if (session == null && !hasWork) throw notFound();
        if (session != null && !ActivitySession.FINISHED.equals(session.getStatus())) {
            session.setStatus(ActivitySession.FINISHED);
            session.setFinishedAt(Instant.now());
            sessions.save(session);
        }
        ActivityReportMail.Status mail = mailer.queue(id, callerId);
        var result = new LinkedHashMap<String, Object>();
        result.put("sessionId", id);
        result.put("status", ActivitySession.FINISHED);
        result.put("mail", mail == null ? "NONE" : mail.name());
        return result;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public Map<String, Object> list(@RequestParam(required = false) String activity,
            @RequestParam(required = false) UUID childId, @RequestParam(required = false) UUID tutorStudentId) {
        CurrentUser caller = users.require();
        if (activity != null && !ActivitySessionRecorder.ACTIVITIES.contains(activity))
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "활동 이름을 확인해 주세요.");
        List<ActivitySession> rows = new ArrayList<>(sessions.findTop200ByUserIdOrderByStartedAtDesc(caller.userId()));
        List<UUID> linked = linkedStudents(caller);
        if (!linked.isEmpty()) {
            Set<UUID> seen = new java.util.HashSet<>(rows.stream().map(ActivitySession::getId).toList());
            sessions.findTop200ByTutorStudentIdInOrderByStartedAtDesc(linked).stream()
                    .filter(row -> seen.add(row.getId())).forEach(rows::add);
            rows.sort(Comparator.comparing(ActivitySession::getStartedAt).reversed());
        }
        var items = rows.stream()
                .filter(row -> activity == null || activity.equals(row.getActivity()))
                .filter(row -> childId == null || childId.equals(row.getChildId()))
                .filter(row -> tutorStudentId == null || tutorStudentId.equals(row.getTutorStudentId()))
                .map(ActivitySessionController::summary).toList();
        return Map.of("sessions", items);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public Map<String, Object> detail(@PathVariable UUID id) {
        CurrentUser caller = users.require();
        ActivitySession session = sessions.findById(id).orElseThrow(ActivitySessionController::notFound);
        boolean owner = Objects.equals(session.getUserId(), caller.userId());
        boolean linkedParent = session.getTutorStudentId() != null && linkedStudents(caller).contains(session.getTutorStudentId());
        if (!owner && !linkedParent) throw notFound();
        var result = summary(session);
        result.put("thought", session.getThought());
        result.put("turns", turns.findBySessionIdOrderBySeqAsc(id).stream().map(turn -> {
            var item = new LinkedHashMap<String, Object>();
            item.put("seq", turn.getSeq());
            item.put("question", turn.getQuestionText());
            item.put("questionSpeakerId", turn.getQuestionSpeakerId());
            item.put("child", turn.getChildText());
            item.put("reply", turn.getReplyText());
            item.put("replySpeakerId", turn.getReplySpeakerId());
            item.put("redirected", turn.isRedirected());
            item.put("inputMode", turn.getInputMode());
            item.put("askedAt", turn.getAskedAt());
            item.put("answeredAt", turn.getAnsweredAt());
            return item;
        }).toList());
        var mailByWork = new LinkedHashMap<UUID, String>();
        mails.findBySessionId(id).forEach(mail -> mailByWork.put(mail.getWorkId(), mail.getStatus().name()));
        result.put("works", works.findBySessionIdOrderByCreatedAtAsc(id).stream()
                .filter(work -> Objects.equals(work.getUserId(), session.getUserId()))
                .map(work -> {
                    var item = new LinkedHashMap<String, Object>();
                    item.put("id", work.getId());
                    item.put("createdAt", work.getCreatedAt());
                    item.put("title", work.getTitle());
                    item.put("body", work.getBody());
                    item.put("layout", work.getLayout());
                    item.put("mail", mailByWork.getOrDefault(work.getId(), "NONE"));
                    return item;
                }).toList());
        return result;
    }

    /** 부모 계정이면 그 부모에게 연결된 학생 id들. 선생님 수업에서 한 활동을 부모도 보게 한다. */
    private List<UUID> linkedStudents(CurrentUser caller) {
        if (caller.role() != Role.PARENT) return List.of();
        return students.findByLinkedParentUser_IdAndDeletedAtIsNullOrderByCreatedAtAsc(caller.userId()).stream()
                .map(TutorStudent::getId).toList();
    }

    private static LinkedHashMap<String, Object> summary(ActivitySession row) {
        var item = new LinkedHashMap<String, Object>();
        item.put("id", row.getId());
        item.put("storyId", row.getStoryId());
        item.put("activity", row.getActivity());
        item.put("childId", row.getChildId());
        item.put("tutorStudentId", row.getTutorStudentId());
        item.put("lessonId", row.getLessonId());
        item.put("status", row.getStatus());
        item.put("startedAt", row.getStartedAt());
        item.put("finishedAt", row.getFinishedAt());
        return item;
    }

    private static ApiException notFound() {
        return ApiException.contractError(ErrorCode.NOT_FOUND, "활동 기록을 찾을 수 없어요.");
    }
}
