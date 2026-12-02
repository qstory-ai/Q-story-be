package com.qstory.backend.provider.audio;

import java.util.Objects;

/** Spoken dialogue and non-spoken delivery instructions must travel separately. */
public record SpeechInput(String text, String style) {
    public SpeechInput {
        text = Objects.requireNonNull(text, "text").trim();
        style = style == null ? "" : style.trim();
    }
}
