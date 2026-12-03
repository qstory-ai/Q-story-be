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
        if (bookQuestions.stream().noneMatch(question -> question.contains("깃발") && question.matches("(?s).*(만들|달|꽂).*"))) return false;
        return candidate.matches("(?s).*(깃발|기둥|돛대).*")
                && candidate.matches("(?s).*(만들고|만든다면|만들래|만들어|만들까|달아|달고|달까|달을|꽂|대신).*?");
    }
}
