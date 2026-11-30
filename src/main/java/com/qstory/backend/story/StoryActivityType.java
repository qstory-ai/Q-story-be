package com.qstory.backend.story;

import java.util.Arrays;
import java.util.Optional;

/** 이야기에 붙는 아이 활동. PRE_READING은 읽기 전에 하고, 나머지는 다 읽은 뒤에 고른다. */
public enum StoryActivityType {
    PRE_READING(null),
    REPORTER("reporter"),
    AUTHOR("author"),
    ROBOT("robot");

    /** 프런트 경로(/stories/:id/activities/{slug})에 쓰는 이름. 독서 전 활동은 고르는 대상이 아니라 없다. */
    private final String afterReadingSlug;

    StoryActivityType(String afterReadingSlug) {
        this.afterReadingSlug = afterReadingSlug;
    }

    public String afterReadingSlug() {
        return afterReadingSlug;
    }

    public static Optional<StoryActivityType> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String name = raw.trim();
        return Arrays.stream(values()).filter(type -> type.name().equals(name)).findFirst();
    }
}
