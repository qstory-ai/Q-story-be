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
        boolean mainCharacter,
        /** 인물 한 줄 소개(117). 꼬마 기자 인물 고르기 카드에 쓴다. 없으면 null이고 화면이 기본 소개를 쓴다. */
        String intro) {

    /** 한 줄 소개가 없는 인물. 테스트와 예전 생성 코드용. */
    public CastEntry(String speakerId, String role, String displayName, String voice, String profile,
            String direction, String samePersonKey, boolean mainCharacter) {
        this(speakerId, role, displayName, voice, profile, direction, samePersonKey, mainCharacter, null);
    }

    /** 주인공 표시가 없는 인물. 테스트와 예전 생성 코드용. */
    public CastEntry(String speakerId, String role, String displayName, String voice, String profile,
            String direction, String samePersonKey) {
        this(speakerId, role, displayName, voice, profile, direction, samePersonKey, false, null);
    }
}
