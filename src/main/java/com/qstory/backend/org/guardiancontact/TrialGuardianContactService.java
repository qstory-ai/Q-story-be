package com.qstory.backend.org.guardiancontact;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.org.dto.AddClassStudentRequest;
import com.qstory.backend.org.dto.ClassStudentResponse;
import com.qstory.backend.org.entity.ClassGroup;
import com.qstory.backend.org.guardiancontact.TrialGuardianContactDtos.Item;
import com.qstory.backend.org.service.ClassService;
import com.qstory.backend.tutor.entity.TutorStudent;
import com.qstory.backend.tutor.repository.TutorStudentRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 체험 모드 보호자 문자 연락처(113). 선생님이 현장에서 아이를 올릴 때 보호자 번호를 같이 받고, 운영진(STAFF)이 목록을 보고
 * "집에서 한 번 더 해 보세요" 문자를 손으로 보낸다. 문자 발송 API는 붙이지 않았다.
 */
@Service
public class TrialGuardianContactService {

    /** 운영진 목록과 보관 기간. 문자 한 번을 위한 번호라 오래 두지 않는다. */
    static final Duration RETENTION = Duration.ofDays(30);
    private static final Pattern MOBILE = Pattern.compile("01[016789]\\d{7,8}");
    private static final int MAX_MARK = 500;

    private final ClassService classService;
    private final TutorStudentRepository tutorStudentRepository;
    private final TrialGuardianContactRepository contacts;

    public TrialGuardianContactService(
            ClassService classService, TutorStudentRepository tutorStudentRepository,
            TrialGuardianContactRepository contacts) {
        this.classService = classService;
        this.tutorStudentRepository = tutorStudentRepository;
        this.contacts = contacts;
    }

    /**
     * 현장 등록. 번호가 없으면 예전처럼 이름만 올린다. 번호가 있으면 동의 확인이 있어야 하고, 번호를 먼저 검사해서
     * 잘못된 번호로 학생만 올라가는 일이 없게 한다. 학생과 연락처는 한 트랜잭션에 저장된다.
     */
    @Transactional
    public ClassStudentResponse addWalkInStudent(CurrentUser caller, UUID classId, AddClassStudentRequest request) {
        String phone = request == null ? null : normalizePhone(request.guardianPhone());
        if (phone != null && !Boolean.TRUE.equals(request.guardianConsent())) {
            throw ApiException.contractError(
                    ErrorCode.CONSENT_REQUIRED, "보호자에게 문자 수신 동의를 받았는지 확인해 주세요.", 400);
        }
        ClassStudentResponse added = classService.addWalkInStudent(caller, classId, request);
        if (phone != null) {
            Instant now = Instant.now();
            contacts.save(TrialGuardianContact.builder()
                    .student(tutorStudentRepository.getReferenceById(added.id()))
                    .phone(phone)
                    .consentedAt(now)
                    .createdAt(now)
                    .build());
        }
        return added;
    }

    /** 숫자만 남긴다. 비었으면 null, 휴대폰 번호 모양이 아니면 400. */
    static String normalizePhone(String input) {
        if (input == null) return null;
        String digits = input.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return null;
        if (!MOBILE.matcher(digits).matches()) {
            throw ApiException.contractError(
                    ErrorCode.VALIDATION_FAILED, "보호자 휴대폰 번호를 다시 확인해 주세요.", 400);
        }
        return digits;
    }

    @Transactional(readOnly = true)
    public List<Item> listRecent() {
        return contacts.findRecent(Instant.now().minus(RETENTION)).stream()
                .map(TrialGuardianContactService::item)
                .toList();
    }

    @Transactional
    public int markSent(List<UUID> ids, Boolean sent) {
        if (ids == null || ids.isEmpty()) return 0;
        if (ids.size() > MAX_MARK) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "한 번에 500명까지 표시할 수 있어요.", 400);
        }
        return contacts.markSent(ids, Boolean.FALSE.equals(sent) ? null : Instant.now());
    }

    static Item item(TrialGuardianContact contact) {
        TutorStudent student = contact.getStudent();
        ClassGroup group = student.getClassGroup();
        boolean linked = student.getLinkedParentUser() != null;
        return new Item(
                contact.getId(), student.getId(), student.getName(),
                group == null ? null : group.getName(),
                group == null || group.getOrganization() == null ? null : group.getOrganization().getName(),
                contact.getPhone(),
                group == null ? null : group.getJoinCode(),
                linked ? null : student.getParentClaimCode(),
                linked, contact.getCreatedAt(), contact.getSentAt());
    }
}
