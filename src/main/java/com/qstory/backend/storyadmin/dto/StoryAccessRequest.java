package com.qstory.backend.storyadmin.dto;

/**
 * 이야기 공개 설정 변경 요청.
 *
 * <p>opensAt은 2027-01-04T00:00:00+09:00처럼 시간대가 붙은 ISO-8601 문자열이다.
 * null이나 빈 문자열이면 공개일을 지워 바로 연다.
 */
public record StoryAccessRequest(Boolean requiresEntitlement, String opensAt) {
}
