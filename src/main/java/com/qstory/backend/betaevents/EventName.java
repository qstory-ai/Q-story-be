package com.qstory.backend.betaevents;

/** 베타 퍼널/텔레메트리 이벤트. 각각 발생시킬 수 있는 소스가 고정되어 있다. */
public enum EventName {
    LANDING_VIEW(EventSource.LANDING),
    LANDING_CTA_CLICK(EventSource.LANDING),
    /** 소개 구역의 발견·표현·탐색 원을 끌어 본 것 - 원 이름만(discover/express/explore), 세션당 원별 1회. */
    INTRO_CIRCLE_DRAG(EventSource.LANDING),
    STORY_STARTED(EventSource.PLAYER),
    SCENE_REACHED(EventSource.PLAYER),
    QUESTION_INVITE_SHOWN(EventSource.PLAYER),
    QUESTION_SKIPPED(EventSource.PLAYER),
    QUESTION_STARTED(EventSource.PLAYER),
    CHOICE_SELECTED(EventSource.PLAYER),
    QUESTION_RESULT(EventSource.PLAYER),
    PLAYBACK_ISSUE(EventSource.PLAYER),
    EXPLICIT_EXIT(EventSource.PLAYER),
    STORY_COMPLETED(EventSource.PLAYER),
    PARENT_REPORT_OPENED(EventSource.PLAYER),
    SURVEY_OPENED(EventSource.PLAYER),
    DIALOGUE_STEP(EventSource.PLAYER),
    // Q-40 UT 데이터 수집 - 앱 진입부터 리포트까지.
    APP_ENTRY(EventSource.APP),
    SIGNUP_STARTED(EventSource.APP),
    SIGNUP_COMPLETED(EventSource.APP),
    CHILD_REGISTERED(EventSource.APP),
    CLASS_JOIN(EventSource.APP),
    CONSENT_SAVED(EventSource.APP),
    PLAYBACK_CONTROL(EventSource.PLAYER),
    REPORT_VIEWED(EventSource.APP),
    REPORT_ACTION(EventSource.APP),
    // 겨울방학 그림책 모험대 사전 신청(12-28). 페이지를 본 것과 신청을 마친 것. 어디서 들어왔는지(entry_from)를 함께 남긴다.
    // 신청 페이지가 앱(HOME-07)에 생길지 랜딩(/winter)에 생길지 정해지지 않아 두 곳 모두 보낼 수 있다.
    WINTER_PREREG_VIEW(EventSource.APP, EventSource.LANDING),
    WINTER_PREREG_SUBMITTED(EventSource.APP, EventSource.LANDING);

    private final EventSource requiredSource;
    private final EventSource otherSource;

    EventName(EventSource requiredSource) {
        this(requiredSource, null);
    }

    EventName(EventSource requiredSource, EventSource otherSource) {
        this.requiredSource = requiredSource;
        this.otherSource = otherSource;
    }

    public EventSource requiredSource() {
        return requiredSource;
    }

    /** 이 이벤트를 이 소스가 보낼 수 있는지. 대부분 한 곳, 사전 신청 이벤트만 앱과 랜딩 두 곳. */
    public boolean acceptsSource(EventSource source) {
        return source != null && (source == requiredSource || source == otherSource);
    }
}
