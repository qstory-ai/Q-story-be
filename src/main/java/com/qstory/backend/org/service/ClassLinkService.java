package com.qstory.backend.org.service;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.Role;
import com.qstory.backend.identity.entity.AppUser;
import com.qstory.backend.identity.repository.AppUserRepository;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.notification.service.NotificationPublisher;
import com.qstory.backend.org.classlink.ClassLinkAttempt;
import com.qstory.backend.org.classlink.ClassLinkAttemptRepository;
import com.qstory.backend.org.classlink.ClassLinkDtos.ClassLinkRequestResponse;
import com.qstory.backend.org.classlink.ClassLinkDtos.CreateClassLinkRequest;
import com.qstory.backend.org.classlink.ClassLinkDtos.ParentClassLinkRequestResponse;
import com.qstory.backend.org.classlink.ClassLinkRequest;
import com.qstory.backend.org.classlink.ClassLinkRequest.Status;
import com.qstory.backend.org.classlink.ClassLinkRequestRepository;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import com.qstory.backend.tutor.service.TutorStudentService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 반 연동 개편(2026-12-08) - 출석표에서 고른 아이를 보호자 번호 뒷자리로 한 번 더 확인하고(148), 확인이 안 되는 보호자가
 * 담임에게 연결을 요청한다(149).
 *
 * <p>뒷자리 확인: 선생님이 명단에 뒷자리를 적어 둔 학생을 rosterStudentId로 고르면 같은 4자리를 보내야 한다. 보호자·학생
 * 쌍마다 틀린 횟수를 세고 3번 틀리면 막는다(4자리라 마구 넣어 보면 맞힐 수 있어서). 뒷자리가 없는 학생과 이름으로 이어지는
 * 경우는 예전처럼 통과하고, 담임에게 가는 연결 확인 알림(TutorStudentService)이 그대로 지킨다.
 *
 * <p>연결 요청: 보호자가 고른 학생과 올릴 아이를 남기면 담임(담임이 없으면 원장)에게 알림이 간다. 수락하면 보호자가 직접
 * 고른 것과 같은 길(enrollParentInClass)로 잇는다.
 */
@Service
public class ClassLinkService {

    static final int MAX_FAILED_ATTEMPTS = 3;

    private final ClassService classService;
    private final TutorStudentRepository tutorStudentRepository;
    private final TutorStudentService tutorStudentService;
    private final ClassLinkAttemptRepository attemptRepository;
    private final ClassLinkRequestRepository requestRepository;
    private final AppUserRepository userRepository;
    private final ChildRepository childRepository;
    private final NotificationPublisher notificationPublisher;

    public ClassLinkService(
            ClassService classService, TutorStudentRepository tutorStudentRepository,
            TutorStudentService tutorStudentService, ClassLinkAttemptRepository attemptRepository,
            ClassLinkRequestRepository requestRepository, AppUserRepository userRepository,
            ChildRepository childRepository, NotificationPublisher notificationPublisher) {
        this.classService = classService;
        this.tutorStudentRepository = tutorStudentRepository;
        this.tutorStudentService = tutorStudentService;
        this.attemptRepository = attemptRepository;
        this.requestRepository = requestRepository;
        this.userRepository = userRepository;
        this.childRepository = childRepository;
        this.notificationPublisher = notificationPublisher;
    }

    /**
     * 로그인한 보호자가 출석표에서 고른 학생의 뒷자리를 확인한다. 반에 잇기(join-existing) 전에 따로 부른다 - 틀린 횟수는
     * 연결이 실패해도 남아야 해서 같은 트랜잭션에 넣지 않는다.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public void verifyRosterPick(CurrentUser caller, String classCode, UUID rosterStudentId, String phoneLast4Input) {
        if (rosterStudentId == null) return;
        ClassGroup classGroup = classService.resolveClassGroup(classCode);
        TutorStudent student = findInClass(classGroup, rosterStudentId);
        if (student == null || isBlank(student.getGuardianPhoneLast4())) return;

        ClassLinkAttempt attempt = attemptRepository
                .findByParentUser_IdAndTutorStudent_Id(caller.userId(), student.getId())
                .orElse(null);
        if (attempt != null && attempt.getFailedCount() >= MAX_FAILED_ATTEMPTS) {
            throw locked();
        }
        if (student.getGuardianPhoneLast4().equals(digits(phoneLast4Input))) return;

        if (attempt == null) {
            attempt = ClassLinkAttempt.builder()
                    .id(UUID.randomUUID())
                    .parentUser(userRepository.getReferenceById(caller.userId()))
                    .tutorStudent(student)
                    .build();
        }
        attempt.setFailedCount(attempt.getFailedCount() + 1);
        attempt.setLastFailedAt(Instant.now());
        attemptRepository.save(attempt);
        int remaining = MAX_FAILED_ATTEMPTS - attempt.getFailedCount();
        if (remaining <= 0) throw locked();
        throw ApiException.contractError(
                ErrorCode.PHONE_LAST4_MISMATCH, "선생님이 등록한 번호와 달라요. " + remaining + "번 더 시도할 수 있어요.", 409);
    }

    /**
     * 가입과 동시에 반에 들어오는 길(POST /v1/classes/join)은 계정이 없어 틀린 횟수를 셀 수 없다. 그래서 뒷자리 확인이
     * 필요한 학생은 여기서 고르지 못하게 하고, 가입한 뒤 출석표에서 고르게 한다.
     */
    @Transactional(readOnly = true)
    public void rejectUnverifiedSignupPick(String classCode, UUID rosterStudentId) {
        if (rosterStudentId == null) return;
        TutorStudent student = findInClass(classService.resolveClassGroup(classCode), rosterStudentId);
        if (student != null && !isBlank(student.getGuardianPhoneLast4())) {
            throw ApiException.contractError(
                    ErrorCode.PHONE_LAST4_REQUIRED, "가입을 마친 뒤 출석표에서 우리 아이를 골라 주세요.", 409);
        }
    }

    /** 보호자가 담임에게 연결을 요청한다. 같은 학생에 대기 중인 요청이 있으면 그 요청을 그대로 돌려준다. */
    @Transactional
    public ParentClassLinkRequestResponse request(CurrentUser caller, CreateClassLinkRequest body) {
        if (body == null || body.rosterStudentId() == null) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "연결할 아이를 골라 주세요.", 400);
        }
        ClassGroup classGroup = classService.resolveClassGroup(body.classCode());
        TutorStudent student = findInClass(classGroup, body.rosterStudentId());
        if (student == null) {
            throw ApiException.contractError(ErrorCode.NOT_FOUND, "반 명단에서 학생을 찾을 수 없어요.", 404);
        }
        if (student.getLinkedParentUser() != null && student.getLinkedParentUser().getId().equals(caller.userId())) {
            throw ApiException.contractError(ErrorCode.DUPLICATE_CHILD_LINK, "이미 연결된 아이예요.", 409);
        }
        Child child = body.childId() == null ? null : childRepository.findByIdAndParent_Id(body.childId(), caller.userId())
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "아이 프로필을 찾을 수 없어요.", 404));
        String childName = child != null ? null : trimToNull(body.childName());
        if (child == null && childName == null) {
            throw ApiException.contractError(ErrorCode.CHILD_INFO_REQUIRED, "아이 이름을 입력해 주세요.");
        }
        var existing = requestRepository.findFirstByTutorStudent_IdAndParentUser_IdAndStatus(
                student.getId(), caller.userId(), Status.PENDING);
        if (existing.isPresent()) return ParentClassLinkRequestResponse.of(existing.get());

        AppUser parent = userRepository.findById(caller.userId())
                .orElseThrow(() -> ApiException.contractError(ErrorCode.UNAUTHENTICATED, "로그인이 필요해요.", 401));
        ClassLinkRequest saved = requestRepository.saveAndFlush(ClassLinkRequest.builder()
                .id(UUID.randomUUID())
                .classGroup(classGroup)
                .tutorStudent(student)
                .parentUser(parent)
                .child(child)
                .childName(childName)
                .childBirthYear(child != null ? null : body.childBirthYear())
                .status(Status.PENDING)
                .createdAt(Instant.now())
                .build());
        notifyReviewer(classGroup, student, parent, saved);
        return ParentClassLinkRequestResponse.of(saved);
    }

    /** 반의 대기 중인 연결 요청(오래된 순). 원장과 담임만 - 지난 담임은 볼 수 없다. */
    @Transactional(readOnly = true)
    public List<ClassLinkRequestResponse> listPending(CurrentUser caller, UUID classId) {
        ClassGroup classGroup = requireReviewer(caller, classId);
        return requestRepository.findByClassGroup_IdAndStatusOrderByCreatedAtAsc(classGroup.getId(), Status.PENDING).stream()
                .map(ClassLinkRequestResponse::of)
                .toList();
    }

    /** 수락 - 보호자가 출석표에서 고른 것과 같은 길로 학생과 보호자를 잇고 보호자에게 알린다. */
    @Transactional
    public ClassLinkRequestResponse accept(CurrentUser caller, UUID classId, UUID requestId) {
        ClassGroup classGroup = requireReviewer(caller, classId);
        if (classGroup.isArchived()) {
            throw ApiException.contractError(ErrorCode.CLASS_ARCHIVED, "지난 반이라 연결할 수 없어요.", 409);
        }
        ClassLinkRequest request = requirePending(classGroup, requestId);
        AppUser parent = userRepository.lockActiveById(request.getParentUser().getId())
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "요청한 보호자를 찾을 수 없어요.", 404));
        Child child = request.getChild();
        tutorStudentService.enrollParentInClass(
                parent, classGroup,
                child != null ? child.getName() : request.getChildName(),
                child != null ? null : request.getChildBirthYear(),
                child != null ? child.getId() : null,
                request.getTutorStudent().getId());
        request.setStatus(Status.ACCEPTED);
        request.setDecidedAt(Instant.now());
        requestRepository.save(request);
        notificationPublisher.publish(
                parent.getId(), "class-link-accepted",
                classGroup.getName() + " 선생님이 연결을 확인했어요",
                "이제 반 소식과 아이 리포트를 받아볼 수 있어요.",
                "/parent", "class-link-accepted:" + request.getId());
        return ClassLinkRequestResponse.of(request);
    }

    /** 거절 - 요청만 닫고 보호자에게 알린다. 학생과 보호자는 그대로다. */
    @Transactional
    public ClassLinkRequestResponse reject(CurrentUser caller, UUID classId, UUID requestId) {
        ClassGroup classGroup = requireReviewer(caller, classId);
        ClassLinkRequest request = requirePending(classGroup, requestId);
        request.setStatus(Status.REJECTED);
        request.setDecidedAt(Instant.now());
        requestRepository.save(request);
        notificationPublisher.publish(
                request.getParentUser().getId(), "class-link-rejected",
                classGroup.getName() + " 연결 요청이 닫혔어요",
                "선생님이 요청을 확인했지만 연결하지 않았어요. 선생님께 직접 문의해 주세요.",
                "/mypage", "class-link-rejected:" + request.getId());
        return ClassLinkRequestResponse.of(request);
    }

    private ClassGroup requireReviewer(CurrentUser caller, UUID classId) {
        ClassService.Access access = classService.requireAccess(caller, classId);
        if (access.level() == ClassService.AccessLevel.FORMER_HOMEROOM) {
            throw ApiException.contractError(ErrorCode.FORBIDDEN, "이 반에 접근할 권한이 없어요.", 403);
        }
        return access.classGroup();
    }

    private ClassLinkRequest requirePending(ClassGroup classGroup, UUID requestId) {
        ClassLinkRequest request = requestRepository.findById(requestId)
                .filter(found -> found.getClassGroup().getId().equals(classGroup.getId()))
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "연결 요청을 찾을 수 없어요.", 404));
        if (request.getStatus() != Status.PENDING) {
            throw ApiException.contractError(ErrorCode.JOIN_REQUEST_ALREADY_DECIDED, "이미 처리한 요청이에요.", 409);
        }
        return request;
    }

    private void notifyReviewer(ClassGroup classGroup, TutorStudent student, AppUser parent, ClassLinkRequest request) {
        String title = classGroup.getName() + " " + student.getName() + " 보호자 연결 요청이 왔어요";
        String body = (parent.getDisplayName() == null ? "보호자" : parent.getDisplayName() + "님")
                + "이 연결을 요청했어요. 반 관리 화면에서 확인해 주세요.";
        String dedup = "class-link-requested:" + request.getId();
        if (classGroup.getTutor() != null) {
            notificationPublisher.publish(classGroup.getTutor().getId(), "class-link-requested", title, body,
                    "/tutor/classes/" + classGroup.getId(), dedup);
        } else if (classGroup.getOrganization() != null) {
            userRepository.findFirstByOrganization_IdAndRoleAndDeletedAtIsNull(classGroup.getOrganization().getId(), Role.DIRECTOR)
                    .ifPresent(director -> notificationPublisher.publish(director.getId(), "class-link-requested", title,
                            body, "/organization/classes/" + classGroup.getId(), dedup));
        }
    }

    private TutorStudent findInClass(ClassGroup classGroup, UUID studentId) {
        return tutorStudentRepository.findById(studentId)
                .filter(student -> student.getDeletedAt() == null
                        && student.getClassGroup() != null
                        && student.getClassGroup().getId().equals(classGroup.getId()))
                .orElse(null);
    }

    private static ApiException locked() {
        return ApiException.contractError(
                ErrorCode.PHONE_LAST4_LOCKED, "여러 번 달라서 더 시도할 수 없어요. 선생님께 연결을 요청해 주세요.", 429);
    }

    static String digits(String value) {
        return value == null ? "" : value.replaceAll("[^0-9]", "");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
