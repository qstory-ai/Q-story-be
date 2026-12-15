package com.qstory.backend.provider.openrouter.util;

import java.text.Normalizer;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Applies only to assistant-generated questions, never to a child's words. */
final class ActivityQuestionGuard {
    private ActivityQuestionGuard() {}
    static String normalized(String text) {
        return Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC).replaceAll("[\\p{P}\\p{Z}\\s]", "").toLowerCase(java.util.Locale.ROOT);
    }
    static boolean repeats(String candidate, List<String> previous) {
        return previous.stream().anyMatch(question -> normalized(question).equals(normalized(candidate)));
    }
    // Regression for the book's flag-making invitation, including the observed indirect pole question.
    // Merely seeing a flag/boat or talking about its colour/feelings is still allowed.
    static boolean previewsFlagMaking(String candidate, List<String> bookQuestions) {
        if (bookQuestions.stream().noneMatch(question -> question.contains("깃발"))) return false;
        if (!candidate.matches("(?s).*(깃발|기둥|돛대).*")) return false;
        return candidate.matches("(?s).*(무엇|어떤|뭘|어떻게).*(만들|달아|달고|달까|달을|꽂).*")
                // QA 12-06(#236): "기둥은 어떤 용도로 쓰려고 세워둔 걸까?", "기둥에 매달린 장갑을 왜 붙여 두었을까?"
                || candidate.matches("(?s).*(왜|용도|쓰려고|쓰일).*(붙|달|매달|끼|꽂|세워).*")
                // QA 12-15: "깃발 자리에 어떤 물건을 걸고 싶어?", "저 깃발에는 어떤 그림을 그려 넣고 싶어?" - 깃발을
                // 무엇으로 바꾸거나 거기에 무엇을 걸고·그려 넣을지 고르게 하는 것도 책 속 깃발 만들기와 같은 활동이다.
                || candidate.matches("(?s).*(무엇|어떤|뭘|무슨|뭐|어떻게).*(걸고|걸어|걸면|걸래|걸을|그려\\s*(넣|주|볼|보)|그리고\\s*싶|그릴|그린다면|넣고|넣어|넣을|붙이|붙여|매달|바꾸|바꿔|바꿀|꾸미|꾸며|꾸밀).*")
                || candidate.matches("(?s).*(네가|너라면|너는).*(배를|깃발을).*(만든다면|만들면|만들어).*");
    }

    /** "어떤 맛 과자"의 "맛"처럼 의문 꾸밈말 뒤에 오는 성질 명사. */
    private static final Pattern ASKED_QUALITY = Pattern.compile("(어떤|무슨)\\s+(맛|색|색깔|모양|냄새|소리|크기|느낌)\\s+([가-힣]+)\\s+[가-힣]");
    /** "어떤 맛 나는 과자", "어떤 색 띤 돌"처럼 성질 명사를 서술어로 받는 말은 자연스럽다. */
    private static final Set<String> QUALITY_VERBS = Set.of("나는", "난", "나던", "내는", "낸", "하는", "한", "띤", "띠는", "가진", "닮은");

    /**
     * QA 12-07(헨젤과 그레텔 표지): "어떤 맛 맛있는 과자"처럼 "어떤 맛" 뒤에 다른 꾸밈말을 겹친 어색한 질문.
     * "어떤 맛있는 과자", "어떤 맛 과자", "어떤 맛이 나는 과자"는 통과한다.
     */
    static boolean stacksModifier(String candidate) {
        var matcher = ASKED_QUALITY.matcher(candidate == null ? "" : candidate);
        while (matcher.find()) {
            String quality = matcher.group(2);
            String next = matcher.group(3);
            if (QUALITY_VERBS.contains(next)) continue;
            if (next.startsWith(quality) || isAdnominal(next)) return true;
        }
        return false;
    }

    /** 관형형 어미로 끝나는지 본다. 끝 글자가 "는"·"던"이거나 받침이 ㄴ이면(예쁜, 달콤한, 커다란) 꾸밈말이다. */
    private static boolean isAdnominal(String word) {
        char last = word.charAt(word.length() - 1);
        if (last == '는' || last == '던') return true;
        if (last < '가' || last > '힣') return false;
        return (last - '가') % 28 == 4;
    }
}
