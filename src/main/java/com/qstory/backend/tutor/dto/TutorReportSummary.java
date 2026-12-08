package com.qstory.backend.tutor.dto;

import com.qstory.backend.storyreport.entity.StoryCompletion;
import java.time.Instant;
import java.util.UUID;

/**
 * 부모가 "수업 리포트" 목록에서 보는 항목. studentName은 이 부모의 아이 중 참여한 학생 이름(둘 이상이면 쉼표로),
 * sessionKind가 CLASS면 className 반이 함께 읽은 기록이다.
 * participantCount는 그 수업에 참여한 학생 수(반 수업은 반 전체, 개별 수업은 1)이고, endStatus는
 * 끝까지 읽었는지(COMPLETED) 중간에 멈췄는지(EXITED)다. 보호자 반·수업 리포트 목록의 "N명 참여"와 상태 칩에 쓴다.
 */
public record TutorReportSummary(
        UUID id,
        String storyId,
        Instant completedAt,
        Integer durationSeconds,
        String studentName,
        String tutorDisplayName,
        String sessionKind,
        String className,
        String organizationName,
        int participantCount,
        String endStatus) {

    public static TutorReportSummary of(StoryCompletion completion, String studentName) {
        return new TutorReportSummary(
                completion.getId(), completion.getStoryId(), completion.getCompletedAt(), completion.getDurationSeconds(),
                studentName,
                completion.getUser().getDisplayName(),
                completion.sessionKind().name(),
                completion.classNameSnapshot(),
                completion.getOrganization() == null ? null : completion.getOrganization().getName(),
                completion.getParticipants().size(),
                completion.getEndStatus());
    }
}
