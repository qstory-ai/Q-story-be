package com.qstory.backend.betaevents.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.qstory.backend.betaevents.EventName;
import com.qstory.backend.betaevents.EventSource;
import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import com.qstory.backend.common.util.ValidationSupport;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** 베타 이벤트 요청 검증과 이벤트별 메타데이터 허용 목록(allow-list). */
@Component
public class BetaEventValidator {

    /** INTRO_CIRCLE_DRAG의 circle - 발견·표현·탐색 원 이름만. */
    static final Set<String> INTRO_CIRCLES = Set.of("discover", "express", "explore");

    private static final Set<String> TOP_LEVEL_KEYS =
            Set.of("event_id", "session_id", "event_name", "source", "occurred_at", "metadata", "schema_version");

    private static final Set<String> COMMON_METADATA_KEYS = Set.of(
            "app_version", "story_version", "viewport_class", "browser_family", "platform_class",
            "traffic_type", "landing_release", "utm_source", "utm_medium", "utm_campaign", "utm_content",
            // 사전 신청 페이지로 들어온 곳(from=email|home_banner|report|landing). 랜딩은 주소의 from을 모든 이벤트에 싣는다.
            "entry_from");

    private static final Set<String> LONG_TEXT_KEYS = Set.of("question_text", "question_intent");

    private static final Map<EventName, Set<String>> METADATA_KEYS = buildMetadataKeys();

    private static final Pattern EMAIL = Pattern.compile("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", Pattern.CASE_INSENSITIVE);
    private static final Pattern PHONE = Pattern.compile("(?:\\+?82[- ]?)?0?1[016789][- ]?\\d{3,4}[- ]?\\d{4}");
    private static final Pattern URL = Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIGIT_RUN = Pattern.compile("\\d{6,}");
    private static final Pattern NAME_PATTERN = Pattern.compile("(?:내|제)\\s*이름은\\s*[\\p{L}]{1,20}");

    public record ParsedEvent(
            UUID eventId, UUID sessionId, EventName eventName, EventSource source, Instant occurredAt,
            Map<String, Object> metadata) {}

    public ParsedEvent parse(JsonNode body) {
        if (body == null || !body.isObject()) {
            throw ApiException.contractError(ErrorCode.INVALID_PAYLOAD, "요청 형식이 올바르지 않아요.");
        }
        Iterator<String> keys = body.fieldNames();
        while (keys.hasNext()) {
            if (!TOP_LEVEL_KEYS.contains(keys.next())) {
                throw ApiException.contractError(ErrorCode.UNSUPPORTED_FIELD, "지원하지 않는 필드예요.");
            }
        }

        UUID eventId = parseUuid(body.path("event_id"));
        UUID sessionId = parseUuid(body.path("session_id"));
        EventName eventName = parseEnum(body.path("event_name").asText(""), EventName.class);
        EventSource source = parseEnum(body.path("source").asText(""), EventSource.class);
        if (eventName == null || !eventName.acceptsSource(source)) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
        }
        if (body.path("schema_version").asInt(-1) != 1) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
        }
        Instant occurredAt = parseOccurredAt(body.path("occurred_at").asText(""));
        Map<String, Object> metadata = parseMetadata(body.path("metadata"), eventName);

        return new ParsedEvent(eventId, sessionId, eventName, source, occurredAt, metadata);
    }

    private Map<String, Object> parseMetadata(JsonNode node, EventName eventName) {
        if (node == null || node.isMissingNode()) {
            if (eventName == EventName.INTRO_CIRCLE_DRAG) {
                throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
            }
            return Map.of();
        }
        if (!node.isObject()) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
        }
        Set<String> allowedKeys = new LinkedHashSet<>(COMMON_METADATA_KEYS);
        allowedKeys.addAll(METADATA_KEYS.getOrDefault(eventName, Set.of()));

        Map<String, Object> metadata = new LinkedHashMap<>();
        Iterator<String> keys = node.fieldNames();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!allowedKeys.contains(key)) {
                throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
            }
            JsonNode value = node.get(key);
            boolean isLongText = LONG_TEXT_KEYS.contains(key);
            metadata.put(key, validatedValue(value, isLongText));
        }
        // 랜딩 소개 원 끌기는 원 이름 셋 중 하나가 꼭 있어야 한다.
        if (eventName == EventName.INTRO_CIRCLE_DRAG && !(metadata.get("circle") instanceof String circle && INTRO_CIRCLES.contains(circle))) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
        }
        return metadata;
    }

    private Object validatedValue(JsonNode value, boolean isLongText) {
        if (value.isBoolean()) {
            return value.asBoolean();
        }
        if (value.isNumber()) {
            double number = value.asDouble();
            if (!Double.isFinite(number) || number < 0) {
                throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
            }
            return value.isIntegralNumber() ? (Object) value.asLong() : (Object) number;
        }
        if (value.isTextual()) {
            String text = value.asText();
            int max = isLongText ? ValidationSupport.MAX_SHORT_TEXT_LENGTH : 80;
            if (text.isEmpty() || text.length() > max) {
                throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
            }
            return isLongText ? sanitizeQuestionText(text) : text;
        }
        throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
    }

    private String sanitizeQuestionText(String value) {
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC);
        normalized = EMAIL.matcher(normalized).replaceAll("[이메일]");
        normalized = URL.matcher(normalized).replaceAll("[링크]");
        normalized = PHONE.matcher(normalized).replaceAll("[연락처]");
        normalized = DIGIT_RUN.matcher(normalized).replaceAll("[숫자]");
        normalized = NAME_PATTERN.matcher(normalized).replaceAll("내 이름은 [이름]");
        normalized = normalized.replaceAll("\\s+", " ").trim();
        return normalized.length() > ValidationSupport.MAX_SHORT_TEXT_LENGTH
                ? normalized.substring(0, ValidationSupport.MAX_SHORT_TEXT_LENGTH) : normalized;
    }

    private UUID parseUuid(JsonNode node) {
        return ValidationSupport.parseUuid(
                node.asText(""), ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
    }

    private <T extends Enum<T>> T parseEnum(String value, Class<T> type) {
        try {
            return Enum.valueOf(type, value.toUpperCase());
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private Instant parseOccurredAt(String value) {
        Instant occurredAt;
        try {
            occurredAt = Instant.parse(value);
        } catch (Exception malformed) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
        }
        Instant now = Instant.now();
        if (occurredAt.isBefore(now.minus(Duration.ofDays(7))) || occurredAt.isAfter(now.plus(Duration.ofMinutes(5)))) {
            throw ApiException.contractError(ErrorCode.VALIDATION_FAILED, "요청 형식이 올바르지 않아요.");
        }
        return occurredAt;
    }

    private static Map<EventName, Set<String>> buildMetadataKeys() {
        Map<EventName, Set<String>> keys = new LinkedHashMap<>();
        keys.put(EventName.LANDING_VIEW, Set.of("page", "entry"));
        keys.put(EventName.LANDING_CTA_CLICK, Set.of("cta_location"));
        keys.put(EventName.INTRO_CIRCLE_DRAG, Set.of("circle"));
        keys.put(EventName.STORY_STARTED, Set.of("resume", "entry_source", "play_setting", "play_session_id"));
        keys.put(EventName.SCENE_REACHED, Set.of("scene_id"));
        keys.put(EventName.QUESTION_INVITE_SHOWN, Set.of("anchor_id", "scene_id"));
        keys.put(EventName.QUESTION_SKIPPED, Set.of("anchor_id", "scene_id", "skip_reason"));
        keys.put(EventName.QUESTION_STARTED, Set.of("anchor_id", "input_mode"));
        keys.put(EventName.CHOICE_SELECTED, Set.of("anchor_id", "scene_id", "option_id", "family_id"));
        // scene_id·fail_reason·family_ids는 실시간 분기 폴링(fe use-live-branch-polling.ts)이
        // live_branch_failed / live_branch_ready 결과에 함께 보내는 키.
        keys.put(EventName.QUESTION_RESULT, Set.of(
                "anchor_id", "scene_id", "route", "result", "fail_reason", "family_ids",
                "failure_stage", "failure_code", "retryable", "attempt_count",
                "latency_ms", "stt_ms", "route_ms", "first_audio_ms", "branch_playback_ms", "stt_attempt_count",
                "first_pass_accepted", "transcript_corrected", "switched_input", "coverage_status",
                "uncovered_intent", "question_text", "question_intent", "family_id", "model_id", "prompt_version"));
        keys.put(EventName.PLAYBACK_ISSUE, Set.of(
                "issue_type", "scene_id", "anchor_id", "family_id", "clip_id", "audio_state", "audio_source",
                "runtime_status", "failure_code", "retryable"));
        keys.put(EventName.EXPLICIT_EXIT, Set.of(
                "reason_code", "scene_id", "anchor_id", "family_id", "clip_id", "audio_state", "audio_source",
                "runtime_status", "failure_code"));
        keys.put(EventName.STORY_COMPLETED, Set.of("duration_seconds", "question_count", "changed_scene_count"));
        keys.put(EventName.PARENT_REPORT_OPENED, Set.of());
        keys.put(EventName.SURVEY_OPENED, Set.of());
        // Q-31 그레텔 대화 한 단계. 아이 말 원문은 남기지 않는다(대화 원문은 conversation_record 보존 정책을 따른다).
        keys.put(EventName.DIALOGUE_STEP, Set.of(
                "anchor_id", "scene_id", "entry_mode", "turn_kind", "help_step", "family_id", "via_suggestion",
                "reply_kind", "elapsed_ms", "turn_number", "latency_ms", "error_code",
                // turn_kind=TRANSCRIBED - 말이 끝난 뒤 받아 적은 문장이 나오기까지(실시간 STREAM과 배치 BATCH 비교).
                "stt_mode", "stt_ms", "stream_tried",
                // turn_kind=FILLER - 답을 기다리는 동안 튼 "생각 중" 말(어떤 녹음인지, 예정보다 늦은 시간).
                "filler_clip", "filler_late_ms",
                // turn_kind=TRY_FAIL·TRY_END - 질문 초대 시도 장면(장면 줄 수, 장면 안 아이 말 수, 어떻게 끝났는지).
                "scene_lines", "attempt_turns", "attempt_end",
                // turn_kind=VOICE_DONE - 그레텔 답 음성 스트리밍 품질(시작 전 모은 시간, 끊긴 횟수·시간, 음성 길이).
                "buffer_wait_ms", "stall_count", "stall_ms", "audio_ms"));
        // Q-40 UT 데이터 수집. 질문 원문 같은 자유 문장은 받지 않는다.
        keys.put(EventName.APP_ENTRY, Set.of("entry", "path", "has_class_code"));
        keys.put(EventName.SIGNUP_STARTED, Set.of("role", "entry"));
        keys.put(EventName.SIGNUP_COMPLETED, Set.of("role", "method", "has_class_code"));
        keys.put(EventName.CHILD_REGISTERED, Set.of("age_years", "age_band"));
        keys.put(EventName.CLASS_JOIN, Set.of("step", "error_code", "via"));
        keys.put(EventName.CONSENT_SAVED, Set.of("voice_research", "report_scope"));
        keys.put(EventName.PLAYBACK_CONTROL, Set.of("action", "scene_id", "clip_id", "play_session_id"));
        keys.put(EventName.REPORT_VIEWED, Set.of("kind", "source", "completion_id", "viewer_role"));
        keys.put(EventName.REPORT_ACTION, Set.of("action", "kind", "completion_id"));
        // 사전 신청. event_code는 메일 이벤트 코드(winter-2027-1). 출처는 공통 키 entry_from과 utm_*.
        keys.put(EventName.WINTER_PREREG_VIEW, Set.of("event_code", "page"));
        keys.put(EventName.WINTER_PREREG_SUBMITTED, Set.of("event_code", "page"));
        return Map.copyOf(keys);
    }
}
