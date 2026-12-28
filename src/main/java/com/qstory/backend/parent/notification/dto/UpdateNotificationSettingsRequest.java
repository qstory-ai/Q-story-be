package com.qstory.backend.parent.notification.dto;

/**
 * 부분 업데이트 - null인 필드는 그대로 두고 값이 있는 필드만 반영한다.
 * marketingSource: 마케팅 수신을 바꾼 곳(MYPAGE, STORY_END). 없으면 MYPAGE로 본다. 동의 이력(user_consent)에 남는다.
 */
public record UpdateNotificationSettingsRequest(
        Boolean marketingEnabled,
        Boolean lessonReminderEnabled,
        Boolean lessonReportEnabled,
        String marketingSource,
        Boolean adventureOpenEnabled,
        Boolean adventureReportEnabled) {

    public UpdateNotificationSettingsRequest(
            Boolean marketingEnabled, Boolean lessonReminderEnabled, Boolean lessonReportEnabled, String marketingSource) {
        this(marketingEnabled, lessonReminderEnabled, lessonReportEnabled, marketingSource, null, null);
    }
}
