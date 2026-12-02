package com.qstory.backend.common.image;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Private profile/credential image, limited to the existing 400 KiB format. */
public record ProfilePhotoData(String contentType, byte[] bytes) {
    public static final int MAX_BYTES = 400 * 1024;
    private static final Pattern DATA_URL = Pattern.compile("^data:(image/(?:jpeg|png|webp));base64,([A-Za-z0-9+/=\\s]+)$");

    public static ProfilePhotoData decode(String dataUrl) {
        Matcher match = DATA_URL.matcher(dataUrl == null ? "" : dataUrl.trim());
        if (!match.matches()) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "사진 파일을 읽지 못했어요. JPG나 PNG 사진을 골라 주세요.");
        }
        String contentType = match.group(1);
        byte[] bytes;
        try {
            bytes = Base64.getMimeDecoder().decode(match.group(2));
        } catch (IllegalArgumentException e) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "사진 파일을 읽지 못했어요. JPG나 PNG 사진을 골라 주세요.");
        }
        if (bytes.length == 0 || !looksLike(contentType, bytes)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "사진 파일을 읽지 못했어요. JPG나 PNG 사진을 골라 주세요.");
        }
        if (bytes.length > MAX_BYTES) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "사진이 너무 커요. 다른 사진을 골라 주세요.");
        }
        return new ProfilePhotoData(contentType, bytes);
    }

    public String dataUrl() {
        return "data:" + contentType + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    /** 이름표(content type)와 실제 바이트가 맞는지 본다. */
    static boolean looksLike(String contentType, byte[] b) {
        return switch (contentType) {
            case "image/jpeg" -> b.length > 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff;
            case "image/png" -> b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
            case "image/webp" -> b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                    && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
            default -> false;
        };
    }

}
