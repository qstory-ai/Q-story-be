package com.qstory.backend.provider.openrouter.util;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** LLM이 돌려준 한국어 답에서 자주 틀리는 표기를 바로잡는다. 아이에게 보이기 전에 한 번 거친다. */
@Component
public class ResponseTextNormalizer {

    private static final List<String[]> RESPONSE_TEXT_CORRECTIONS = List.of(
            new String[] {"다가지지", "다가가지"},
            new String[] {"살쳐보", "살펴보"},
            new String[] {"날개를 날개짓하", "날갯짓하"});

    /**
     * 한국어 문장에 섞여 나온 외국어 단어(QA 12-03: "정말 davvero 멋져"). 라틴 글자 네 자 이상인 단어만 본다.
     * TV · OK · AI 같은 짧은 말과 Q-Story는 남긴다.
     */
    private static final Pattern FOREIGN_WORD = Pattern.compile("(?<![A-Za-z\\-])(?!Story\\b)[A-Za-zÀ-ÿ]{4,}(?![A-Za-z])");

    public String normalizeKoreanResponseText(String value) {
        String text = value;
        for (String[] correction : RESPONSE_TEXT_CORRECTIONS) {
            text = text.replace(correction[0], correction[1]);
        }
        return withoutForeignWords(text);
    }

    /** 한글이 있는 문장에서만 외국어 단어를 지운다. 지운 자리의 겹친 공백과 문장부호 앞 공백을 정리한다. */
    static String withoutForeignWords(String text) {
        if (text == null || !text.matches("(?s).*[가-힣].*") || !FOREIGN_WORD.matcher(text).find()) return text;
        return FOREIGN_WORD.matcher(text).replaceAll("")
                .replaceAll("[ \\t]{2,}", " ")
                .replaceAll(" +([,.!?…])", "$1")
                .replaceAll("(?m)^ +| +$", "");
    }
}
