package com.qstory.backend.provider.openrouter.util;

import java.text.Normalizer;
import java.util.List;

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
                || candidate.matches("(?s).*(왜|용도|쓰려고|쓰일).*(붙|달|매달|끼|꽂|세워).*");
    }
}
