package com.qstory.backend.story;

public record CastEntry(
        String speakerId,
        String role,
        String displayName,
        String voice,
        String profile,
        String direction,
        String samePersonKey,
        /** 이야기의 주인공(115). 꼬마 기자 인터뷰는 주인공만 고를 수 있다. */
        boolean mainCharacter) {

    /** 주인공 표시가 없는 인물. 테스트와 예전 생성 코드용. */
    public CastEntry(String speakerId, String role, String displayName, String voice, String profile,
            String direction, String samePersonKey) {
        this(speakerId, role, displayName, voice, profile, direction, samePersonKey, false);
    }
}
