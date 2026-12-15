package com.qstory.backend.common.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 아이가 좋아하는 유명 캐릭터 이름(아이언맨, 옵티머스 프라임 등). 아이가 말한 것은 그대로 두지만, 우리가 만들어 결과 활동지·자격증에
 * 싣는 글과 그림 설명에는 남기지 않는다(QA 12-07 그림, QA 12-15 로봇 이름 "단이를 위해 언제나 출동하는 아이언맨 로봇").
 */
public final class FranchiseNames {

    private FranchiseNames() {}

    /** 영어 장면 설명(그림)에 남은 이름. */
    public static final Pattern ENGLISH = Pattern.compile(
            "(?i)\\b(iron\\s*-?\\s*man|tony\\s+stark|war\\s*machine|ultron|optimus(\\s+prime)?|megatron|transformers?|"
                    + "gundam|mazinger(\\s*z)?|evangelion|power\\s*rangers?|robocop|terminator|astro\\s*boy|wall-?e|baymax|"
                    + "mega\\s*man|ultraman|spider\\s*-?\\s*man|batman|superman|captain\\s+america)\\b('s)?");

    /** 한국어로 쓴 이름. */
    public static final Pattern KOREAN = Pattern.compile(
            "아이언\\s*맨|토니\\s*스타크|워\\s*머신|옵티머스(\\s*프라임)?|범블비|메가트론|트랜스포머|건담|마징가(\\s*Z)?|에반게리온|"
                    + "파워\\s*레인저|로보캅|터미네이터|아톰|월-?E|베이맥스|록맨|울트라맨|스파이더\\s*맨|배트맨|슈퍼맨|캡틴\\s*아메리카|또봇|헬로\\s*카봇|카봇");

    /** 이름 바로 뒤 조사 - 받침 없는 이름(범블비가)을 받침 있는 "영웅"으로 바꿀 때 조사도 맞춘다. 뒤에 한글이 이어지면 조사로 보지 않는다. */
    private static final Pattern KOREAN_WITH_PARTICLE = Pattern.compile(
            "(" + KOREAN.pattern() + ")(?:(가|이|는|은|를|을|와|과|으로|로)(?![가-힣]))?");

    private static final String HERO = "영웅";

    /** 결과 글(로봇 이름·활동지 본문)에서 유명 캐릭터 이름을 "영웅"으로 바꾼다. 나머지 글은 그대로 둔다. */
    public static String scrubKorean(String text) {
        if (text == null || text.isEmpty()) return text;
        Matcher matcher = KOREAN_WITH_PARTICLE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String particle = matcher.group(matcher.groupCount());
            matcher.appendReplacement(out, Matcher.quoteReplacement(HERO + afterConsonant(particle)));
        }
        matcher.appendTail(out);
        String scrubbed = ENGLISH.matcher(out.toString()).replaceAll(HERO);
        // "영웅 영웅 로봇"처럼 이름 두 개가 붙어 있던 자리를 하나로.
        return scrubbed.replaceAll("영웅(\\s+영웅)+", HERO);
    }

    /** "영웅"은 받침(ㅇ)으로 끝나니 받침 뒤 조사로 맞춘다. */
    private static String afterConsonant(String particle) {
        if (particle == null) return "";
        return switch (particle) {
            case "가", "이" -> "이";
            case "는", "은" -> "은";
            case "를", "을" -> "을";
            case "와", "과" -> "과";
            case "로", "으로" -> "으로";
            default -> particle;
        };
    }

    public static boolean containsAny(String text) {
        return text != null && (KOREAN.matcher(text).find() || ENGLISH.matcher(text).find());
    }
}
