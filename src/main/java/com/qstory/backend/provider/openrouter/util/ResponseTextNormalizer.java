package com.qstory.backend.provider.openrouter.util;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** LLM이 돌려준 한국어 답에서 자주 틀리는 표기를 바로잡는다. 아이에게 보이기 전에 한 번 거친다. */
@Component
public class ResponseTextNormalizer {

    private static final List<String[]> RESPONSE_TEXT_CORRECTIONS = List.of(
            new String[] {"다가지지", "다가가지"},
            new String[] {"살쳐보", "살펴보"},
            new String[] {"날개를 날개짓하", "날갯짓하"},
            // QA 12-15: "맡고 오게"가 "믯고 오게"로 나왔다. 믯은 한국어에서 쓰지 않는 글자라 모델이 맡을 잘못 낸 것이다.
            new String[] {"믯", "맡"},
            // QA 12-15: 꼬마 기자단 힌트에 "만드려고"가 나왔다. 만들다는 ㄹ을 살려 "만들려고·만들려면·만들려는"이다.
            new String[] {"만드려", "만들려"});

    /**
     * 한국어 문장에 섞여 나온 외국어 단어(QA 12-03: "정말 davvero 멋져", QA 12-12: "thật 정말 멋지다").
     * 라틴 문자 전체(베트남어 ậ 같은 확장 글자와 따로 붙은 성조 부호까지)로 이어진 단어를 본다.
     * 네 자 이상이거나 악센트 붙은 글자가 섞이면 지운다. TV · OK · AI 같은 짧은 영어와 Q-Story는 남긴다.
     * 예전에는 À-ÿ까지만 봐서 "thật"이 th · t로 끊겨 보였고 그대로 아이 화면에 나갔다.
     */
    private static final Pattern LATIN_WORD = Pattern.compile("(?<![\\p{IsLatin}\\p{M}\\-])(?!Story\\b)[\\p{IsLatin}\\p{M}]+(?![\\p{IsLatin}\\p{M}])");
    private static final Pattern PLAIN_ASCII = Pattern.compile("[A-Za-z]+");

    static boolean isForeignWord(String word) {
        return word.length() >= 4 || !PLAIN_ASCII.matcher(word).matches();
    }

    public String normalizeKoreanResponseText(String value) {
        String text = value;
        for (String[] correction : RESPONSE_TEXT_CORRECTIONS) {
            text = text.replace(correction[0], correction[1]);
        }
        return withoutForeignWords(text);
    }

    /** 한글이 있는 문장에서만 외국어 단어를 지운다. 지운 자리의 겹친 공백과 문장부호 앞 공백을 정리한다. */
    public static String withoutForeignWords(String text) {
        if (text == null || !text.matches("(?s).*[가-힣].*")) return text;
        if (LATIN_WORD.matcher(text).results().noneMatch(word -> isForeignWord(word.group()))) return text;
        return LATIN_WORD.matcher(text).replaceAll(word -> isForeignWord(word.group()) ? "" : Matcher.quoteReplacement(word.group()))
                .replaceAll("[ \\t]{2,}", " ")
                .replaceAll(" +([,.!?…])", "$1")
                .replaceAll("(?m)^ +| +$", "");
    }

    private static final Pattern HANGUL_WORD = Pattern.compile("\\S*[가-힣]\\S*");

    /**
     * 모든 AI 응답에 거는 넓은 그물(12-31 "davvero"가 모험대·표지 질문처럼 정리를 안 거치는 응답으로 다시 나왔다).
     * 한국어 단어가 외국어 단어보다 많거나 같은 문장에서만 지운다. 영어로 쓰는 그림 설명(imagePrompt)에 아이 이름 같은
     * 한글이 한두 개 섞여도 통째로 지워지지 않게 하려는 것이다.
     */
    public static String withoutStrayForeignWords(String text) {
        if (text == null || !text.matches("(?s).*[가-힣].*")) return text;
        long hangul = HANGUL_WORD.matcher(text).results().count();
        long foreign = LATIN_WORD.matcher(text).results().filter(word -> isForeignWord(word.group())).count();
        if (foreign == 0 || hangul < foreign) return text;
        return withoutForeignWords(text);
    }
}
