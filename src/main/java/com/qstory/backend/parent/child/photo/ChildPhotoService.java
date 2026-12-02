package com.qstory.backend.parent.child.photo;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.identity.security.CurrentUser;
import com.qstory.backend.parent.child.entity.Child;
import com.qstory.backend.parent.child.repository.ChildRepository;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 아이 프로필 사진(114). 보호자만 자기 아이 사진을 올리고 읽고 지운다.
 * 남의 아이는 ChildService처럼 404로 숨긴다.
 *
 * <p>사진은 data URL(JSON)로 주고받는다. 화면에서 512px 정도로 줄여 올리므로 몇십 KB다.
 * 바이트 앞부분(매직 넘버)으로 실제 이미지인지 한 번 더 본다.
 */
@Service
public class ChildPhotoService {

    /** 줄인 사진은 보통 30~80KB. 넉넉히 잡되 원본 사진을 그대로 올리는 건 막는다. */
    static final int MAX_BYTES = 400 * 1024;

    private static final Pattern DATA_URL = Pattern.compile("^data:(image/(?:jpeg|png|webp));base64,([A-Za-z0-9+/=\\s]+)$");

    private final ChildRepository children;
    private final ChildPhotoRepository photos;

    public ChildPhotoService(ChildRepository children, ChildPhotoRepository photos) {
        this.children = children;
        this.photos = photos;
    }

    public Optional<Map<String, String>> get(CurrentUser caller, UUID childId) {
        Child child = requireOwn(caller, childId);
        return photos.findById(child.getId())
                .map(photo -> Map.of("dataUrl", "data:" + photo.getContentType() + ";base64,"
                        + Base64.getEncoder().encodeToString(photo.getContent())));
    }

    @Transactional
    public Map<String, Object> put(CurrentUser caller, UUID childId, String dataUrl) {
        Child child = requireOwn(caller, childId);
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
        Instant now = Instant.now();
        ChildPhoto photo = photos.findById(child.getId()).orElseGet(ChildPhoto::new);
        photo.setChildId(child.getId());
        photo.setContent(bytes);
        photo.setContentType(contentType);
        photo.setUpdatedAt(now);
        photos.save(photo);
        child.setPhotoUpdatedAt(now);
        child.setUpdatedAt(now);
        children.save(child);
        return Map.of("photoUpdatedAt", now);
    }

    @Transactional
    public void delete(CurrentUser caller, UUID childId) {
        Child child = requireOwn(caller, childId);
        if (photos.existsById(child.getId())) photos.deleteById(child.getId());
        if (child.getPhotoUpdatedAt() != null) {
            child.setPhotoUpdatedAt(null);
            child.setUpdatedAt(Instant.now());
            children.save(child);
        }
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

    private Child requireOwn(CurrentUser caller, UUID childId) {
        return children.findByIdAndParent_Id(childId, caller.userId())
                .orElseThrow(() -> ApiException.contractError(ErrorCode.NOT_FOUND, "아이 프로필을 찾을 수 없어요.", 404));
    }
}
