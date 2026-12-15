package com.qstory.backend.common.util;

import java.util.regex.Pattern;

/**
 * 아이를 부를 이름(QA 12-15: 큐돌이는 "민서라면", 다른 글은 "김민서는"으로 섞였다). 화면(FE)과 같은 규칙이다:
 * 앞뒤 공백을 지운 이름이 한글 세 글자뿐이면 첫 글자(한 글자 성)를 뗀다(김민서 → 민서). 그 밖(두 글자·네 글자 이름,
 * 띄어 쓴 이름, 영문 이름)은 그대로 둔다 - 두 글자 성(남궁, 선우)이나 외자 이름을 잘못 자르지 않으려고.
 */
public final class ChildGivenName {

    private static final Pattern THREE_HANGUL = Pattern.compile("^[가-힣]{3}$");

    private ChildGivenName() {}

    /** 부를 이름. 비었으면 null. */
    public static String of(String name) {
        if (name == null || name.isBlank()) return null;
        String trimmed = name.strip();
        return THREE_HANGUL.matcher(trimmed).matches() ? trimmed.substring(1) : trimmed;
    }
}
