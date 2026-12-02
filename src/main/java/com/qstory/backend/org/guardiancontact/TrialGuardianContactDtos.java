package com.qstory.backend.org.guardiancontact;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TrialGuardianContactDtos {
    private TrialGuardianContactDtos() {}

    /**
     * 운영진 목록 한 줄. joinCode와 claimCode로 FE가 보호자 연결 링크를 만든다(태블릿 완료 화면 QR과 같은 링크).
     * 보호자가 이미 연결했으면 claimCode는 null이고 linked가 true다. 그때는 반 링크만 쓰면 된다.
     */
    public record Item(
            UUID id, UUID studentId, String childName, String className, String organizationName,
            String phone, String joinCode, String claimCode, boolean linked,
            Instant createdAt, Instant sentAt) {}

    /** sent=false면 보냄 표시를 되돌린다. */
    public record MarkSentRequest(List<UUID> ids, Boolean sent) {}
}
