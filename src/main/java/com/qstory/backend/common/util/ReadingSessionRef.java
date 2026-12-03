package com.qstory.backend.common.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/** Stable comparison value for report/activity association; never an authorization credential. */
public final class ReadingSessionRef {
    private ReadingSessionRef() {}
    public static String of(UUID id) {
        if (id == null) return null;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(("qstory-reading:" + id).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
}
