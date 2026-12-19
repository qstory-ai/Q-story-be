package com.qstory.backend.adminnotice;

import com.qstory.backend.identity.Role;

/**
 * 앱 알림을 눌렀을 때 갈 곳. 관리자가 경로를 직접 쓰지 않고 이 목록에서 고른다.
 * 실제 경로는 받는 사람 역할에 맞춰 고른다. FE entities/auth/model/home-path.ts의 homePathFor, libraryPathFor,
 * subscriptionPathFor와 같은 규칙이라 FE 경로가 바뀌면 같이 고친다.
 */
public enum NoticeLink {
    NONE("링크 없음"),
    HOME("홈"),
    LIBRARY("서재"),
    MYPAGE("마이페이지"),
    SUBSCRIPTION("이용권"),
    SETTINGS("알림 설정");

    private final String label;

    NoticeLink(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 역할에 맞는 앱 안 경로. NONE이면 null(알림만 보고 끝난다). */
    public String pathFor(Role role) {
        return switch (this) {
            case NONE -> null;
            case HOME -> home(role);
            case LIBRARY -> switch (role) {
                case PARENT -> "/library";
                case TUTOR -> "/tutor/library";
                default -> home(role);
            };
            case MYPAGE -> "/mypage";
            case SUBSCRIPTION -> role == Role.DIRECTOR ? "/organization/subscription" : "/mypage/subscription";
            case SETTINGS -> "/mypage/settings";
        };
    }

    private static String home(Role role) {
        return switch (role) {
            case DIRECTOR -> "/organization";
            case PARENT -> "/parent";
            case TUTOR -> "/tutor";
            case STAFF -> "/staff";
            case QA -> "/qa";
        };
    }
}
